import argparse
import json
import logging
import msvcrt
import os
from pathlib import Path
import time
from uuid import uuid4

import oci
from oci.core import models
from oci.exceptions import RequestException, ServiceError
from oci.pagination import list_call_get_all_results


REGION = "ap-osaka-1"
NAME = "signletter-prod"
SHAPE = "VM.Standard.A1.Flex"
OCPUS = 1
MEMORY_GB = 6
BOOT_GB = 50
RETRY_SECONDS = 90
TOKEN_MAX_AGE_SECONDS = 23 * 60 * 60
NO_RETRY = oci.retry.NoneRetryStrategy()


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def save_state(path, state):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(state), encoding="utf-8")
    os.replace(temporary, path)


def read_oci(operation, *args, **kwargs):
    for attempt in range(4):
        try:
            return operation(*args, **kwargs)
        except ServiceError as error:
            if error.status != 401 or attempt == 3:
                raise
            logging.warning("OCI read returned HTTP 401. Rechecking in 1 second.")
            time.sleep(1)


def find_instance(compute, compartment):
    matching = read_oci(
        list_call_get_all_results,
        compute.list_instances, compartment, display_name=NAME
    ).data
    active = [
        instance for instance in matching
        if instance.lifecycle_state != "TERMINATED"
    ]
    if len(active) > 1:
        raise ValueError(f"Multiple active instances named {NAME}.")
    if not active:
        return None
    instance = active[0]
    if (
        instance.shape != SHAPE
        or instance.shape_config.ocpus != OCPUS
        or instance.shape_config.memory_in_gbs != MEMORY_GB
    ):
        raise ValueError(f"Existing instance {NAME} has a different shape configuration.")
    return instance.id


def verify_capacity_limits(limits, tenancy, domain):
    budgets = (
        ("compute", "standard-a1-core-count", OCPUS, 2),
        ("compute", "standard-a1-memory-count", MEMORY_GB, 12),
        ("block-storage", "total-free-storage-gb", BOOT_GB, 200),
    )
    for service, limit, requested, free_limit in budgets:
        resource = read_oci(
            limits.get_resource_availability,
            service, limit, tenancy, availability_domain=domain
        ).data
        used = resource.fractional_usage
        if used is None:
            used = resource.used
        if (
            used is None or resource.available is None
            or used + requested > free_limit or resource.available < requested
        ):
            raise ValueError(f"Cannot verify sufficient Always Free allowance for {limit}.")


def get_launch_details(identity, compute, network, tenancy, settings):
    regions = read_oci(identity.list_region_subscriptions, tenancy).data
    if not any(region.region_name == REGION and region.is_home_region for region in regions):
        raise ValueError("Osaka must be the tenancy home region.")

    domains = read_oci(identity.list_availability_domains, tenancy).data
    if len(domains) != 1 or not domains[0].name.endswith("-AD-1"):
        raise ValueError("Expected exactly one Osaka availability domain ending in AD-1.")

    image = read_oci(compute.get_image, settings["image_id"]).data
    if not image.display_name.startswith((
        "Canonical-Ubuntu-24.04-aarch64-",
        "Canonical-Ubuntu-24.04-Minimal-aarch64-",
    )):
        raise ValueError("Select a Canonical Ubuntu 24.04 ARM64 platform image.")

    subnet = read_oci(network.get_subnet, settings["subnet_id"]).data
    if subnet.prohibit_public_ip_on_vnic:
        raise ValueError("The selected subnet must permit a public IPv4 address.")

    key = Path(settings["ssh_public_key_path"]).expanduser().read_text(encoding="utf-8").strip()
    if len(key.splitlines()) != 1 or not key.startswith(("ssh-rsa ", "ssh-ed25519 ")):
        raise ValueError("Set ssh_public_key_path to the OpenSSH public key (.pub).")

    return models.LaunchInstanceDetails(
        display_name=NAME,
        compartment_id=tenancy,
        availability_domain=domains[0].name,
        shape=SHAPE,
        shape_config=models.LaunchInstanceShapeConfigDetails(
            ocpus=OCPUS, memory_in_gbs=MEMORY_GB
        ),
        source_details=models.InstanceSourceViaImageDetails(
            image_id=image.id, boot_volume_size_in_gbs=BOOT_GB, boot_volume_vpus_per_gb=10
        ),
        create_vnic_details=models.CreateVnicDetails(subnet_id=subnet.id, assign_public_ip=True),
        metadata={"ssh_authorized_keys": key},
    )


def get_or_launch(compute, details, verify_limits, state_path, state):
    while True:
        existing = find_instance(compute, details.compartment_id)
        if existing:
            return existing
        verify_limits()
        now = time.time()
        if now - state.get("token_created_at", 0) >= TOKEN_MAX_AGE_SECONDS:
            if state.get("uncertain"):
                raise ValueError("The earlier request could not be reconciled before its token expired.")
            state.update(token=str(uuid4()), token_created_at=now)
        previous_uncertain = state.get("uncertain", False)
        state["uncertain"] = True
        save_state(state_path, state)
        try:
            launched = compute.launch_instance(
                details, opc_retry_token=state["token"], retry_strategy=NO_RETRY
            ).data
        except ServiceError as error:
            if error.status in {409, 500} and "out of capacity" in error.message.lower():
                state["uncertain"] = previous_uncertain
                save_state(state_path, state)
                logging.info("A1 host capacity unavailable. Retrying in %s seconds.", RETRY_SECONDS)
            elif error.status == 429 or 500 <= error.status < 600:
                logging.warning("OCI returned HTTP %s. Reconciling in %s seconds.", error.status, RETRY_SECONDS)
            else:
                raise
        except RequestException:
            logging.warning("OCI response unavailable. Reconciling in %s seconds.", RETRY_SECONDS)
        else:
            return launched.id
        time.sleep(RETRY_SECONDS)


def wait_until_running(compute, network, compartment, instance_id):
    while True:
        try:
            instance = compute.get_instance(instance_id).data
        except ServiceError as error:
            if error.status != 429 and not 500 <= error.status < 600:
                raise
            logging.warning("OCI status lookup returned HTTP %s. Checking again in 30 seconds.", error.status)
            time.sleep(30)
            continue
        except RequestException:
            logging.warning("OCI status lookup timed out. Checking again in 30 seconds.")
            time.sleep(30)
            continue
        logging.info("Instance status: %s", instance.lifecycle_state)
        if instance.lifecycle_state == "RUNNING":
            try:
                attachments = list_call_get_all_results(
                    compute.list_vnic_attachments, compartment, instance_id=instance_id
                ).data
                for attachment in attachments:
                    if attachment.lifecycle_state == "ATTACHED":
                        vnic = network.get_vnic(attachment.vnic_id).data
                        if vnic.is_primary and vnic.public_ip:
                            logging.info("Public IPv4: %s", vnic.public_ip)
                            return
            except (ServiceError, RequestException) as error:
                logging.warning("Public IPv4 lookup failed: %s", error)
            logging.info("Check the instance details in OCI for its public IPv4.")
            return
        elif instance.lifecycle_state not in {"PROVISIONING", "STARTING"}:
            raise ValueError(f"Instance entered {instance.lifecycle_state}; inspect the OCI console.")
        time.sleep(30)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("settings", type=Path)
    parser.add_argument("--check", action="store_true", help="Run read-only preflight.")
    args = parser.parse_args()
    root = Path(os.environ["LOCALAPPDATA"]) / "Signletter-OCI"
    root.mkdir(exist_ok=True)
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(message)s",
        handlers=[logging.StreamHandler(), logging.FileHandler(root / "launch.log", encoding="utf-8")],
    )
    try:
        with (root / "launch.lock").open("a+b") as lock:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            settings = read_json(args.settings)
            config = oci.config.from_file(profile_name=settings.get("profile", "DEFAULT"))
            tenancy = config["tenancy"]
            config["region"] = REGION
            identity = oci.identity.IdentityClient(config)
            compute = oci.core.ComputeClient(config, timeout=(10, 30))
            network = oci.core.VirtualNetworkClient(config)
            limits = oci.limits.LimitsClient(config)
            details = get_launch_details(identity, compute, network, tenancy, settings)

            def verify_limits():
                verify_capacity_limits(limits, tenancy, details.availability_domain)

            state_path = root / "state.json"
            state = read_json(state_path) if state_path.exists() else {}
            target = [tenancy, REGION, settings["subnet_id"], settings["image_id"], NAME]
            if state and state.get("target") != target:
                raise ValueError("Saved state is for a different launch request.")
            state["target"] = target
            instance_id = state.get("instance_id") or find_instance(compute, tenancy)
            if not instance_id:
                verify_limits()
            if args.check:
                logging.info("Read-only preflight passed.")
                return 0
            instance_id = instance_id or get_or_launch(compute, details, verify_limits, state_path, state)
            state["instance_id"] = instance_id
            save_state(state_path, state)
            wait_until_running(compute, network, tenancy, instance_id)
            return 0
    except (KeyError, OSError, ValueError, ServiceError, RequestException, oci.exceptions.ConfigFileNotFound) as error:
        logging.error("%s", error)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
