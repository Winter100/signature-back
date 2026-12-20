package com.project.sign.storage.service;

import com.jayway.jsonpath.JsonPath;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.storage.entities.ImageDeletion;
import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import com.project.sign.storage.repository.ImageDeletionRepository;
import com.project.sign.storage.repository.ImageUploadRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "JWT_REFRESH_SECRET_BASE64=ICEiIyQlJikoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=",
        "spring.datasource.url=${STORAGE_TEST_DB_URL:jdbc:h2:mem:storage-api;MODE=PostgreSQL}",
        "spring.datasource.username=${STORAGE_TEST_DB_USER:sa}",
        "spring.datasource.password=${STORAGE_TEST_DB_PASSWORD:}",
        "spring.jpa.hibernate.ddl-auto=${STORAGE_TEST_DDL_MODE:create-drop}",
        "spring.flyway.enabled=false",
        "storage.r2.bucket=test",
        "storage.r2.endpoint=https://test-account.r2.cloudflarestorage.com",
        "storage.r2.access-key-id=test",
        "storage.r2.secret-access-key=test",
        "storage.r2.signature-bucket=private-signatures",
        "storage.r2.signature-access-key-id=test",
        "storage.r2.signature-secret-access-key=test"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class StorageApiTests {
    private static final String UPLOADS = "/api/v1/storage/uploads";
    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired SignRequestRepository signRequests;
    @Autowired SignatureRepository signatures;
    @Autowired ImageUploadRepository uploads;
    @Autowired ImageDeletionRepository deletions;
    @Autowired MemberImageStorage images;
    @Autowired SignatureImageStorage giftImages;
    @Autowired JdbcTemplate jdbc;
    @Autowired ScheduledAnnotationBeanPostProcessor scheduledTasks;
    @MockitoSpyBean(name = "r2Storage") R2Storage storage;
    @MockitoSpyBean(name = "signatureR2Storage") R2Storage signatureStorage;

    @Test
    void sharedBucketsDoNotScheduleUnreferencedImageScansByDefault() {
        List<String> scheduledMethods = scheduledTasks.getScheduledTasks().stream()
                .map(Object::toString)
                .map(task -> task.substring(task.lastIndexOf('.') + 1))
                .toList();

        assertThat(scheduledMethods)
                .contains("deleteDueImages", "purgeRecords")
                .doesNotContain("deleteUnreferencedImages");
    }

    @Test
    void platformMarkRequiresAdminAndOnlyVerifiedMarksReplaceTheCurrentImage() throws Exception {
        long adminId = createMember("platform-mark-admin");
        long creatorId = createMember("platform-mark-creator");
        jdbc.update("update members set role = 'ADMIN' where id = ?", adminId);
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", creatorId);
        var admin = jwt().jwt(token -> token.subject(Long.toString(adminId)))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        var creator = jwt().jwt(token -> token.subject(Long.toString(creatorId)))
                .authorities(new SimpleGrantedAuthority("ROLE_CREATOR"));
        String markRequest = """
                {"purpose":"PLATFORM_MARK","contentType":"image/png","contentLength":123}
                """;
        mvc.perform(post(UPLOADS).with(creator).contentType(MediaType.APPLICATION_JSON).content(markRequest))
                .andExpect(status().isForbidden());
        mvc.perform(post(UPLOADS).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content(markRequest.replace("123", "524289")))
                .andExpect(status().isBadRequest());
        String adminPath = "/api/v1/admin/platforms";
        String catalog = "/api/v1/member/creator/platforms";
        int platformId = JsonPath.read(mvc.perform(post(adminPath).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"Platform mark fixture\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put(catalog).with(creator).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lists\":[%d]}".formatted(platformId)))
                .andExpect(status().isNoContent());
        String path = adminPath + "/" + platformId + "/image";
        String issued = mvc.perform(post(UPLOADS).with(admin).contentType(MediaType.APPLICATION_JSON).content(markRequest))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(issued, "$.key");
        String payload = "{\"imageKey\":\"%s\"}".formatted(key);
        mvc.perform(put(path).with(creator).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isConflict());

        byte[] image = png();
        doNothing().when(storage).verifyMetadata(argThat(upload -> upload.getId().toString().equals(key)));
        doReturn(new MemberImageStorage.Image("image/png", new byte[12]))
                .doReturn(new MemberImageStorage.Image("image/png", image))
                .when(storage).readPermanent("staging/" + key);
        doNothing().when(storage).promote("staging/" + key, "platforms/marks/" + key);
        doReturn(new MemberImageStorage.Image("image/png", image)).when(storage).readPermanent("platforms/marks/" + key);
        mvc.perform(post(UPLOADS + "/" + key + "/complete").with(admin)).andExpect(status().isUnprocessableContent());
        mvc.perform(post(UPLOADS + "/" + key + "/complete").with(admin)).andExpect(status().isOk());
        String imageUrl = "/api/v1/member/platform-images/" + key;
        mvc.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imageUrl").value(imageUrl));
        mvc.perform(get(imageUrl)).andExpect(status().isOk()).andExpect(content().bytes(image));
        mvc.perform(get(catalog)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + platformId + ")].imageUrl")
                        .value(org.hamcrest.Matchers.contains(imageUrl)));
        mvc.perform(get("/api/v1/member/allow/creators")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + creatorId + ")].platformDetails[0].imageUrl")
                        .value(org.hamcrest.Matchers.contains(imageUrl)));
        jdbc.update("update members set allow_sign = false where id = ?", creatorId);

        UUID wrongPurpose = upload(adminId, ImagePurpose.PROFILE, true, false);
        mvc.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageKey\":\"%s\"}".formatted(wrongPurpose)))
                .andExpect(status().isConflict());
        mvc.perform(get(imageUrl)).andExpect(status().isOk());
        UUID replacement = upload(adminId, ImagePurpose.PLATFORM_MARK, true, false);
        doNothing().when(storage).promote("staging/" + replacement, "platforms/marks/" + replacement);
        mvc.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageKey\":\"%s\"}".formatted(replacement)))
                .andExpect(status().isOk());
        assertThat(deletions.existsById("platforms/marks/" + key)).isTrue();
        mvc.perform(get(imageUrl)).andExpect(status().isNotFound());
        mvc.perform(delete(path).with(admin)).andExpect(status().isNoContent());
        assertThat(deletions.existsById("platforms/marks/" + replacement)).isTrue();
    }

    @Test
    void signatureUploadAndVerificationUseOnlyThePrivateBucket() throws Exception {
        long owner = createMember("private-signature-storage");
        var result = mvc.perform(post(UPLOADS).with(jwt().jwt(token -> token.subject(Long.toString(owner))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purpose":"SIGNATURE","contentType":"image/png","contentLength":123}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(result, "$.uploadUrl");
        String key = JsonPath.read(result, "$.key");
        assertThat(java.net.URI.create(url).getPath()).contains("/private-signatures/staging/" + key);
        doNothing().when(signatureStorage).verifyMetadata(argThat(upload -> upload.getId().toString().equals(key)));

        mvc.perform(post(UPLOADS + "/" + key + "/complete").with(jwt().jwt(token -> token.subject(Long.toString(owner)))))
                .andExpect(status().isOk());
        verify(signatureStorage).verifyMetadata(argThat(upload -> upload.getId().toString().equals(key)));
        verify(storage, never()).verifyMetadata(argThat(upload -> upload.getId().toString().equals(key)));
    }

    @Test
    void listsSentGiftsAndProtectsDeletedAndPrivateContent() throws Exception {
        long creator = createMember("sent-gift-creator");
        long otherCreator = createMember("sent-gift-other");
        long fan = createMember("sent-gift-fan");
        jdbc.update("update members set role = 'CREATOR' where id in (?, ?)", creator, otherCreator);
        Member sender = members.findById(creator).orElseThrow();
        Member recipient = members.findById(fan).orElseThrow();
        byte[] png = png();
        var legacy = signatures.saveAndFlush(new Signature("Card nickname", "Former message", sender, recipient,
                "data:image/png;base64," + Base64.getEncoder().encodeToString(png), List.of()));
        UUID key = UUID.randomUUID();
        var gift = signatures.saveAndFlush(Signature.gift("Another card", "Thank you", sender, recipient, key));
        signatures.saveAndFlush(new Signature("Personal", null, sender, sender, null, List.of()));
        jdbc.update("update signature set created_at = current_date where id in (?, ?)", legacy.getId(), gift.getId());
        String path = "/api/v1/sign/gifts/sent";
        String latest = path + "/" + gift.getId();
        String older = path + "/" + legacy.getId();
        var senderAuth = jwt().jwt(token -> token.subject(Long.toString(creator)));
        var fanAuth = jwt().jwt(token -> token.subject(Long.toString(fan)));
        var otherAuth = jwt().jwt(token -> token.subject(Long.toString(otherCreator)));

        mvc.perform(get(path).with(senderAuth).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(gift.getId()))
                .andExpect(jsonPath("$.items[0].fanNickname").value("sent-gift-fan"))
                .andExpect(jsonPath("$.items[0].imageKey").doesNotHaveJsonPath());
        mvc.perform(get(path).with(senderAuth).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].recipientNickname").value("Card nickname"));
        mvc.perform(get(path).with(senderAuth).param("size", "51")).andExpect(status().isBadRequest());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(fanAuth)).andExpect(status().isForbidden());
        mvc.perform(get(latest).with(otherAuth)).andExpect(status().isNotFound());
        mvc.perform(get(latest + "/image").with(otherAuth)).andExpect(status().isNotFound());
        mvc.perform(get(latest).with(senderAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Thank you"));

        doReturn(new MemberImageStorage.Image("image/png", png)).when(signatureStorage).readPermanent("signatures/" + key);
        mvc.perform(get(latest + "/image").with(senderAuth)).andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(get(older + "/image").with(senderAuth)).andExpect(status().isOk()).andExpect(content().bytes(png));

        mvc.perform(delete("/api/v1/sign/" + legacy.getId()).with(fanAuth)).andExpect(status().isNoContent());
        mvc.perform(get(path).with(senderAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.items[1].deleted").value(true));
        mvc.perform(get(older).with(senderAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasImage").value(false))
                .andExpect(jsonPath("$.message").isEmpty());
        mvc.perform(get(older + "/image").with(senderAuth)).andExpect(status().isNotFound());
    }

    @Test
    void deletingAnAlreadyDeletedGiftLeavesTheOriginalDeletionTime() throws Exception {
        long senderId = createMember("repeat-delete-sender");
        long ownerId = createMember("repeat-delete-owner");
        Member sender = members.findById(senderId).orElseThrow();
        Member owner = members.findById(ownerId).orElseThrow();
        Long giftId = signatures.saveAndFlush(Signature.gift("Recipient", null, sender, owner, UUID.randomUUID())).getId();
        String path = "/api/v1/sign/" + giftId;
        var auth = jwt().jwt(token -> token.subject(Long.toString(ownerId)));

        mvc.perform(delete(path).with(auth)).andExpect(status().isNoContent());
        var deletedAt = signatures.findById(giftId).orElseThrow().getDeletedAt();

        assertThatThrownBy(() -> mvc.perform(delete(path).with(auth)))
                .hasRootCauseInstanceOf(IllegalStateException.class);
        assertThat(signatures.findById(giftId).orElseThrow().getDeletedAt()).isEqualTo(deletedAt);
    }

    @Test
    void rejectingRequestsStaysPrivateAndDoesNotResetTheDailyLimit() throws Exception {
        long fan = createMember("reject-sign-fan");
        long creator = createMember("reject-sign-creator");
        long other = createMember("reject-sign-other");
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id in (?, ?)", creator, other);
        var fanAuth = jwt().jwt(token -> token.subject(Long.toString(fan)));
        var creatorAuth = jwt().jwt(token -> token.subject(Long.toString(creator)));
        var otherAuth = jwt().jwt(token -> token.subject(Long.toString(other)));
        String path = "/api/v1/sign/request";
        String submitPath = path + "/" + creator;
        String payload = "{\"nickname\":\"Fan\"}";
        mvc.perform(post(submitPath).with(fanAuth).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated());
        Long id = jdbc.queryForObject("select id from sign_request where fan_id = ?", Long.class, fan);
        String rejection = path + "/" + id + "/reject";
        String before = mvc.perform(get(path + "/fan").with(fanAuth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mvc.perform(put(rejection)).andExpect(status().isUnauthorized());
        mvc.perform(put(rejection).with(fanAuth)).andExpect(status().isForbidden());
        mvc.perform(put(rejection).with(otherAuth)).andExpect(status().isForbidden());
        mvc.perform(put(rejection).with(creatorAuth)).andExpect(status().isNoContent());
        mvc.perform(put(rejection).with(creatorAuth)).andExpect(status().isConflict());
        mvc.perform(get(path + "/fan").with(fanAuth)).andExpect(status().isOk()).andExpect(content().string(before));
        mvc.perform(get("/api/v1/member/summary").with(fanAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(1));
        mvc.perform(get(path).param("status", "PENDING").with(creatorAuth))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(path).param("status", "REJECT").with(creatorAuth))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(submitPath + "/today").with(fanAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.id").value(id));
        mvc.perform(post(submitPath).with(fanAuth).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from sign_request where fan_id = ?", Long.class, fan)).isEqualTo(1L);

        jdbc.update("update sign_request set request_at = ? where id = ?",
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).minusDays(1), id);
        mvc.perform(post(submitPath).with(fanAuth).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from sign_request where fan_id = ?", Long.class, fan)).isEqualTo(2L);
        jdbc.update("update members set allow_sign = false where id = ?", creator);
    }

    @Test
    void onlyOneOfGiftAndRejectionCanWin() throws Exception {
        long fan = createMember("race-reject-fan");
        long creator = createMember("race-reject-creator");
        jdbc.update("update members set role = 'CREATOR' where id = ?", creator);
        Long id = signRequests.saveAndFlush(new SignRequest(
                members.findById(fan).orElseThrow(), members.findById(creator).orElseThrow(),
                "Fan", null, null, java.time.LocalDate.now())).getId();
        String path = "/api/v1/sign/request/" + id;
        UUID key = upload(creator, ImagePurpose.SIGNATURE, true, false);
        doNothing().when(signatureStorage).promote(anyString(), argThat(object -> object.startsWith("signatures/")));

        try (var pool = Executors.newFixedThreadPool(2)) {
            var gift = pool.submit(() -> sendGift(path + "/gift", creator, key).andReturn().getResponse().getStatus());
            var rejection = pool.submit(() -> mvc.perform(put(path + "/reject")
                    .with(jwt().jwt(token -> token.subject(Long.toString(creator))))).andReturn().getResponse().getStatus());
            assertThat(List.of(gift.get(10, TimeUnit.SECONDS), rejection.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
            String result = jdbc.queryForObject("select status from sign_request where id = ?", String.class, id);
            assertThat(result).isEqualTo(gift.get() == 204 ? "RESOLVE" : "REJECT");
            assertThat(signatures.existsByImageKey(key)).isEqualTo(gift.get() == 204);
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void giftsExactlyOnceUsingVerifiedImageAndOnlyTheFanCanReadIt(CapturedOutput output) throws Exception {
        long fan = createMember("r2-gift-fan");
        long creator = createMember("r2-gift-creator");
        long other = createMember("r2-gift-other");
        jdbc.update("update members set role = 'CREATOR' where id in (?, ?)", creator, other);
        Long requestId = signRequests.saveAndFlush(new SignRequest(
                members.findById(fan).orElseThrow(), members.findById(creator).orElseThrow(),
                "Alex", null, null, java.time.LocalDate.now())).getId();
        String path = "/api/v1/sign/request/" + requestId + "/gift";
        UUID first = upload(creator, ImagePurpose.SIGNATURE, true, false);
        UUID second = upload(creator, ImagePurpose.SIGNATURE, true, false);
        UUID foreign = upload(other, ImagePurpose.SIGNATURE, true, false);
        UUID pending = upload(creator, ImagePurpose.SIGNATURE, false, false);
        UUID profile = upload(creator, ImagePurpose.PROFILE, true, false);
        UUID expired = upload(creator, ImagePurpose.SIGNATURE, true, true);

        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(giftPayload(first)))
                .andExpect(status().isUnauthorized());
        sendGift(path, other, first).andExpect(status().isForbidden());
        sendGift(path, fan, first).andExpect(status().isForbidden());
        sendGift(path, creator, foreign).andExpect(status().isNotFound());
        sendGift(path, creator, pending).andExpect(status().isUnprocessableContent());
        sendGift(path, creator, profile).andExpect(status().isUnprocessableContent());
        sendGift(path, creator, expired).andExpect(status().isGone());
        assertThat(output.getOut()).doesNotContain("event=sign.gift.completed", "event=storage.r2.unavailable");
        assertThat(jdbc.queryForObject("select status from sign_request where id = ?", String.class, requestId))
                .isEqualTo("PENDING");

        doNothing().when(signatureStorage).promote(anyString(), argThat(key -> key.startsWith("signatures/")));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var attempt1 = pool.submit(() -> sendGift(path, creator, first).andReturn().getResponse().getStatus());
            var attempt2 = pool.submit(() -> sendGift(path, creator, second).andReturn().getResponse().getStatus());
            assertThat(java.util.List.of(attempt1.get(10, TimeUnit.SECONDS), attempt2.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
        }

        var gift = jdbc.queryForMap("""
                select id, sign_image_key, sign_image, message, nickname, creator_nickname
                from signature where creator_id = ? and owner_id = ?
                """, creator, fan);
        assertThat(output.getOut().lines().filter(line -> line.contains("event=sign.gift.completed")))
                .singleElement().asString()
                .contains("signRequestId=" + requestId, "signatureId=" + gift.get("id"), "creatorId=" + creator)
                .doesNotContain("Thank you!", "Alex");
        UUID attached = (UUID) gift.get("sign_image_key");
        assertThat(attached).isIn(first, second);
        assertThat(gift).containsEntry("sign_image", null).containsEntry("message", "Thank you!")
                .containsEntry("nickname", "Alex").containsEntry("creator_nickname", "r2-gift-creator");
        assertThat(uploads.findById(attached).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.ATTACHED);
        UUID unattached = attached.equals(first) ? second : first;
        assertThat(uploads.findById(unattached).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.VERIFIED);
        assertThat(jdbc.queryForObject("select status from sign_request where id = ?", String.class, requestId))
                .isEqualTo("RESOLVE");

        mvc.perform(get("/api/v1/sign/gift").with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].imageKey").value(attached.toString()))
                .andExpect(jsonPath("$[0].message").value("Thank you!"))
                .andExpect(jsonPath("$[0].recipientNickname").value("Alex"))
                .andExpect(jsonPath("$[0].creator.id").value(creator))
                .andExpect(jsonPath("$[0].creatorNickname").value("r2-gift-creator"))
                .andExpect(jsonPath("$[0].creator.nickname").value("r2-gift-creator"))
                .andExpect(jsonPath("$[0].creator.role").value("CREATOR"));

        jdbc.update("update members set nickname = 'renamed-creator' where id = ?", creator);
        mvc.perform(get("/api/v1/sign/gift").with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recipientNickname").value("Alex"))
                .andExpect(jsonPath("$[0].creatorNickname").value("r2-gift-creator"))
                .andExpect(jsonPath("$[0].creator.nickname").value("renamed-creator"));

        jdbc.update("delete from sign_request where id = ?", requestId);
        jdbc.update("delete from members where id = ?", creator);
        mvc.perform(get("/api/v1/sign/gift").with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recipientNickname").value("Alex"))
                .andExpect(jsonPath("$[0].creatorNickname").value("r2-gift-creator"))
                .andExpect(jsonPath("$[0].creator.id").value(creator));
        String imagePath = "/api/v1/sign/" + gift.get("id") + "/image";
        mvc.perform(get(imagePath)).andExpect(status().isUnauthorized());
        mvc.perform(get(imagePath).with(jwt().jwt(token -> token.subject(Long.toString(other)))))
                .andExpect(status().isNotFound());
        byte[] png = png();
        doReturn(new MemberImageStorage.Image("image/png", png)).when(signatureStorage).readPermanent("signatures/" + attached);
        mvc.perform(get(imagePath).with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));

        String signaturePath = "/api/v1/sign/" + gift.get("id");
        saveMemo(signaturePath, other, "Not mine").andExpect(status().isForbidden());
        saveMemo(signaturePath, fan, "x".repeat(256)).andExpect(status().isBadRequest());
        saveMemo(signaturePath, fan, "  My memory  ").andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/sign/gift").with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].description").value("My memory"))
                .andExpect(jsonPath("$[0].message").value("Thank you!"));
        saveMemo(signaturePath, fan, " ").andExpect(status().isNoContent());
        assertThat(jdbc.queryForMap("select description from signature where id = ?", gift.get("id")))
                .containsEntry("description", null);
        jdbc.update("update signature set deleted_at = current_timestamp where id = ?", gift.get("id"));
        saveMemo(signaturePath, fan, "Deleted").andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/sign/gift").with(jwt().jwt(token -> token.subject(Long.toString(fan)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    private ResultActions saveMemo(String path, long owner, String description) throws Exception {
        return mvc.perform(put(path).with(jwt().jwt(token -> token.subject(Long.toString(owner))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"description":"%s"}
                        """.formatted(description)));
    }

    private ResultActions sendGift(String path, long creator, UUID key) throws Exception {
        return mvc.perform(post(path).with(jwt().jwt(token -> token.subject(Long.toString(creator))))
                .contentType(MediaType.APPLICATION_JSON).content(giftPayload(key)));
    }

    private static String giftPayload(UUID key) {
        return """
                {"imageKey":"%s","message":"Thank you!"}
                """.formatted(key);
    }

    @Test
    void issuesAndCompletesAnUploadForItsOwner() throws Exception {
        var owner = members.save(new Member("storage-owner@example.com", "password", "storage-owner"));
        var other = members.save(new Member("storage-other@example.com", "password", "storage-other"));
        var payload = """
                {"purpose":"PROFILE","contentType":"image/png","contentLength":123}
                """;

        mvc.perform(post(UPLOADS).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isUnauthorized());
        var response = mvc.perform(post(UPLOADS).with(jwt().jwt(token -> token.subject(owner.getId().toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.headers['Content-Type']").value("image/png"))
                .andReturn().getResponse();
        UUID id = UUID.fromString(JsonPath.read(response.getContentAsString(), "$.key"));
        String uploadUrl = JsonPath.read(response.getContentAsString(), "$.uploadUrl");
        assertThat(uploadUrl).startsWith("https://test-account.r2.cloudflarestorage.com/test/staging/");
        assertThat(uploads.findById(id).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.PENDING);
        doNothing().when(storage).verifyMetadata(argThat(upload -> upload.getId().equals(id)));

        String complete = UPLOADS + "/" + id + "/complete";
        mvc.perform(post(complete).with(jwt().jwt(token -> token.subject(other.getId().toString()))))
                .andExpect(status().isNotFound());
        mvc.perform(post(complete).with(jwt().jwt(token -> token.subject(owner.getId().toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.key").value(id.toString()));
        assertThat(uploads.findById(id).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.VERIFIED);
        mvc.perform(post(complete).with(jwt().jwt(token -> token.subject(owner.getId().toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.key").value(id.toString()));
    }

    @Test
    void attachesOnlyVerifiedOwnedProfileImagesAndKeepsCurrentImageOnFailure() throws Exception {
        Long owner = createMember("profile-owner");
        Long other = createMember("profile-other");
        byte[] bytes = png();
        doNothing().when(storage).promote(anyString(), anyString());
        doReturn(new MemberImageStorage.Image("image/png", bytes)).when(storage).readPermanent(anyString());

        UUID first = upload(owner, ImagePurpose.PROFILE, true, false);
        UUID pending = upload(owner, ImagePurpose.PROFILE, false, false);
        UUID wrongPurpose = upload(owner, ImagePurpose.SIGNATURE, true, false);
        UUID expired = upload(owner, ImagePurpose.PROFILE, true, true);
        String url = "/api/v1/member/profile-images/" + first;
        mvc.perform(get(url)).andExpect(status().isNotFound());
        updateProfile(other, first, "profile-other").andExpect(status().isNotFound());
        updateProfile(owner, pending, "profile-owner").andExpect(status().isConflict());
        updateProfile(owner, wrongPurpose, "profile-owner").andExpect(status().isConflict());
        updateProfile(owner, expired, "profile-owner").andExpect(status().isGone());
        assertThat(uploads.findById(first).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.VERIFIED);
        updateProfile(owner, first, "profile-other").andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("profile-other"))
                .andExpect(jsonPath("$.profileImage").value(url));
        updateProfile(owner, null, "profile-owner").andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImage").value(url));
        String oldObject = "members/profile/" + first;
        updateProfile(owner, first, "profile-owner").andExpect(status().isOk());
        mvc.perform(get("/api/v1/member/summary").with(jwt().jwt(token -> token.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities[*].type",
                        org.hamcrest.Matchers.contains("PROFILE_UPDATED", "PROFILE_UPDATED")));
        assertThat(deletions.existsById(oldObject)).isFalse();
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().bytes(bytes));

        UUID second = upload(owner, ImagePurpose.PROFILE, true, false);
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .doNothing().when(storage).promote("staging/" + second, "members/profile/" + second);
        updateProfile(owner, second, "profile-owner").andExpect(status().isServiceUnavailable());
        assertThat(members.findById(owner).orElseThrow().getProfileImageKey()).isEqualTo(first);
        assertThat(deletions.existsById(oldObject)).isFalse();
        assertThat(uploads.findById(second).orElseThrow().getStatus()).isEqualTo(ImageUpload.Status.VERIFIED);
        updateProfile(owner, second, "profile-owner").andExpect(status().isOk());
        var deletion = deletions.findById(oldObject).orElseThrow();
        assertThat(deletion.getNextAttemptAt()).isEqualTo(MemberImageStorage.firstDeletionAt(deletion.getRemovedAt()));
        verify(storage, never()).delete(oldObject);
        mvc.perform(get(url)).andExpect(status().isNotFound());
        updateProfile(owner, first, "profile-owner").andExpect(status().isConflict());
    }

    @Test
    void creatorUsesProfileAndPhotoCardRoutesAreRemoved() throws Exception {
        Long creator = createMember("profile-creator");
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", creator);
        String subject = creator.toString();
        String removedSettings = "/api/v1/member/creator-settings/photo-card";
        mvc.perform(get(removedSettings).with(jwt().jwt(token -> token.subject(subject))))
                .andExpect(status().isNotFound());
        mvc.perform(put(removedSettings).with(jwt().jwt(token -> token.subject(subject))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/member/creators/photo-cards/" + UUID.randomUUID())
                        .with(jwt().jwt(token -> token.subject(subject))))
                .andExpect(status().isNotFound());
        mvc.perform(post(UPLOADS).with(jwt().jwt(token -> token.subject(subject)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purpose":"PHOTO_CARD","contentType":"image/png","contentLength":123}
                                """))
                .andExpect(status().isBadRequest());
        mvc.perform(post(UPLOADS).with(jwt().jwt(token -> token.subject(subject)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purpose":"SIGNATURE","contentType":"image/png","contentLength":123}
                                """))
                .andExpect(status().isCreated());

        UUID key = upload(creator, ImagePurpose.PROFILE, true, false);
        doNothing().when(storage).promote(anyString(), anyString());
        doReturn(new MemberImageStorage.Image("image/png", png())).when(storage).readPermanent(anyString());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> mvc.perform(put("/api/v1/member/profile")
                            .with(jwt().jwt(token -> token.subject(subject)))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"profileImageKey":"%s"}
                                    """.formatted(key)))
                    .andExpect(jsonPath("$.nickname").value("profile-creator"))
                    .andReturn().getResponse().getStatus());
            var second = executor.submit(() -> updateProfile(creator, key, "profile-creator")
                    .andReturn().getResponse().getStatus());
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }

        String url = "/api/v1/member/profile-images/" + key;
        mvc.perform(get(url)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/member/allow/creators")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].profileImage").value(url))
                .andExpect(jsonPath("$[0].photoCardUrl").doesNotHaveJsonPath());
        mvc.perform(post("/api/v1/member/creator/sign")
                        .with(jwt().jwt(token -> token.subject(subject))
                                .authorities(new SimpleGrantedAuthority("ROLE_CREATOR")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":false}"))
                .andExpect(status().isNoContent());
        assertThat(members.findById(creator).orElseThrow().getAllowSign()).isFalse();
    }

    @Test
    void deletionWaitsForMidnightAndRetriesOncePerNightAcrossWorkers() throws Exception {
        Instant removed = Instant.parse("2020-12-03T06:00:00Z");
        Instant first = Instant.parse("2020-12-04T15:00:00Z");
        Instant second = Instant.parse("2020-12-05T15:00:00Z");
        Instant third = Instant.parse("2020-12-06T15:00:00Z");
        assertThat(MemberImageStorage.firstDeletionAt(removed)).isEqualTo(first);
        assertThat(MemberImageStorage.firstDeletionAt(first.minusSeconds(86400))).isEqualTo(first);

        String key = "members/photo-card/" + UUID.randomUUID();
        deletions.save(new ImageDeletion(key, removed, first));
        doThrow(S3Exception.builder().statusCode(503).build())
                .doThrow(S3Exception.builder().statusCode(503).build())
                .doNothing().when(storage).delete(key);

        images.deleteDueImages(Clock.fixed(first.minusSeconds(1), ZoneOffset.UTC));
        verify(storage, never()).delete(key);
        Clock firstMidnight = Clock.fixed(first, ZoneOffset.UTC);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstWorker = executor.submit(() -> images.deleteDueImages(firstMidnight));
            var secondWorker = executor.submit(() -> images.deleteDueImages(firstMidnight));
            firstWorker.get(10, TimeUnit.SECONDS);
            secondWorker.get(10, TimeUnit.SECONDS);
        }
        verify(storage, times(1)).delete(key);
        var pending = deletions.findById(key).orElseThrow();
        assertThat(pending.getFailureCount()).isEqualTo(1);
        assertThat(pending.getNextAttemptAt()).isEqualTo(second);
        assertThat(pending.getDeletedAt()).isNull();

        // The second midnight was missed. Resume on the next scheduled run.
        images.deleteDueImages(Clock.fixed(third, ZoneOffset.UTC));
        pending = deletions.findById(key).orElseThrow();
        assertThat(pending.getFailureCount()).isEqualTo(2);
        Instant fourth = Instant.parse("2020-12-07T15:00:00Z");
        assertThat(pending.getNextAttemptAt()).isEqualTo(fourth);
        images.deleteDueImages(Clock.fixed(fourth, ZoneOffset.UTC));
        images.deleteDueImages(Clock.fixed(fourth, ZoneOffset.UTC));

        var completed = deletions.findById(key).orElseThrow();
        assertThat(completed.getFailureCount()).isEqualTo(2);
        assertThat(completed.getDeletedAt()).isEqualTo(fourth);
        verify(storage, times(3)).delete(key);
    }

    @Test
    void defersDeletionWhileImageIsStillReferenced() {
        Long owner = createMember("retained-profile");
        UUID key = UUID.randomUUID();
        jdbc.update("update members set profile_image_key = ? where id = ?", key, owner);
        String objectKey = "members/profile/" + key;
        Instant due = Instant.parse("2020-12-04T15:00:00Z");
        deletions.save(new ImageDeletion(objectKey, due.minusSeconds(86400), due));

        images.deleteDueImages(Clock.fixed(due, ZoneOffset.UTC));

        verify(storage, never()).delete(objectKey);
        var deletion = deletions.findById(objectKey).orElseThrow();
        assertThat(deletion.getFailureCount()).isZero();
        assertThat(deletion.getDeletedAt()).isNull();
        assertThat(deletion.getNextAttemptAt()).isEqualTo(Instant.parse("2020-12-05T15:00:00Z"));
    }

    @Test
    void personalSignaturesRequirePathsAndRestrictAccessToTheirOwner() throws Exception {
        String path = "/api/v1/me/signatures";
        Long owner = createMember("personal-signature-owner");
        Long stranger = createMember("personal-signature-stranger");
        var ownJwt = jwt().jwt(token -> token.subject(owner.toString()));
        var otherJwt = jwt().jwt(token -> token.subject(stranger.toString()));
        UUID first = upload(owner, ImagePurpose.SIGNATURE, true, false);
        UUID second = UUID.randomUUID();
        UUID expired = upload(owner, ImagePurpose.SIGNATURE, true, true);
        doNothing().when(signatureStorage).promote(anyString(), anyString());

        String recording = """
                {"version":1,"strokes":[{"pen":{"color":"#112233","width":5,"erase":false},
                  "points":[{"x":10,"y":20,"time":0},{"x":50,"y":70,"time":350}]}]}
                """;
        String firstRequest = """
                {"imageKey":"%s","representative":true,"recording":%s,"title":"  Practice  ","description":"  First draft  "}
                """.formatted(first, recording);
        mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON)
                        .content(firstRequest.replace("\"time\":350", "\"time\":-1")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON)
                        .content(firstRequest.replace(recording, "null")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).with(otherJwt).contentType(MediaType.APPLICATION_JSON).content(firstRequest))
                .andExpect(status().isNotFound());
        mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON)
                        .content(firstRequest.replace(first.toString(), expired.toString())))
                .andExpect(status().isGone());
        var firstResult = mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON).content(firstRequest))
                .andExpect(status().isCreated()).andReturn();
        Number firstId = JsonPath.read(firstResult.getResponse().getContentAsString(), "$.id");
        mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON).content(firstRequest))
                .andExpect(status().isUnprocessableContent());
        jdbc.update("insert into personal_signature (owner_id, image_key, created_at) values (?, ?, current_timestamp)",
                owner, second);
        Long secondId = jdbc.queryForObject("select id from personal_signature where image_key = ?", Long.class, second);

        mvc.perform(get(path).with(otherJwt)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(path).with(ownJwt)).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].hasRecording").value(false))
                .andExpect(jsonPath("$[1].representative").value(true))
                .andExpect(jsonPath("$[1].title").value("Practice"))
                .andExpect(jsonPath("$[1].description").value("First draft"));
        mvc.perform(get(path + "/" + firstId).with(ownJwt))
                .andExpect(jsonPath("$.recording.strokes[0].points[1].time").value(350.0));
        mvc.perform(get(path + "/" + secondId).with(ownJwt))
                .andExpect(jsonPath("$.recording").hasJsonPath()).andExpect(jsonPath("$.recording").doesNotExist());
        mvc.perform(get(path + "/" + firstId).with(otherJwt)).andExpect(status().isNotFound());
        mvc.perform(get(path + "/" + firstId + "/image").with(otherJwt)).andExpect(status().isNotFound());
        mvc.perform(put(path + "/" + firstId + "/representative").with(otherJwt)).andExpect(status().isNotFound());
        var bytes = png();
        doReturn(new MemberImageStorage.Image("image/png", bytes)).when(signatureStorage).readPermanent("signatures/" + first);
        mvc.perform(get(path + "/" + firstId + "/image").with(ownJwt)).andExpect(content().bytes(bytes));

        String firstRepresentative = path + "/" + firstId + "/representative";
        String secondRepresentative = path + "/" + secondId + "/representative";
        mvc.perform(delete(firstRepresentative)).andExpect(status().isUnauthorized());
        mvc.perform(delete(firstRepresentative).with(otherJwt)).andExpect(status().isNotFound());
        mvc.perform(delete(firstRepresentative).with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(delete(firstRepresentative).with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(get(path).with(ownJwt))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.representative == true)]", hasSize(0)))
                .andExpect(jsonPath("$[1].title").value("Practice"))
                .andExpect(jsonPath("$[1].description").value("First draft"));
        mvc.perform(get(path + "/" + firstId).with(ownJwt))
                .andExpect(jsonPath("$.recording.strokes[0].points[1].time").value(350.0));
        mvc.perform(get(path + "/" + firstId + "/image").with(ownJwt)).andExpect(content().bytes(bytes));
        verify(signatureStorage, never()).delete("signatures/" + first);

        mvc.perform(put(path + "/" + secondId + "/representative").with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(put(path + "/" + secondId + "/representative").with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/member/summary").with(ownJwt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities[*].type", org.hamcrest.Matchers.contains(
                        "REPRESENTATIVE_SIGNATURE_SET", "PERSONAL_SIGNATURE_SAVED_AS_REPRESENTATIVE")));
        mvc.perform(get("/api/v1/member/summary").with(otherJwt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities").isEmpty());
        mvc.perform(get(path).with(ownJwt)).andExpect(jsonPath("$[0].representative").value(true))
                .andExpect(jsonPath("$[1].representative").value(false));
        try (var tasks = Executors.newFixedThreadPool(2)) {
            var left = tasks.submit(() -> mvc.perform(put(path + "/" + firstId + "/representative").with(ownJwt))
                    .andExpect(status().isNoContent()));
            var right = tasks.submit(() -> mvc.perform(put(path + "/" + secondId + "/representative").with(ownJwt))
                    .andExpect(status().isNoContent()));
            left.get(10, TimeUnit.SECONDS);
            right.get(10, TimeUnit.SECONDS);
        }
        mvc.perform(get(path).with(ownJwt)).andExpect(jsonPath("$[?(@.representative == true)]", hasSize(1)));

        mvc.perform(put(firstRepresentative).with(ownJwt)).andExpect(status().isNoContent());
        try (var tasks = Executors.newFixedThreadPool(2)) {
            var clear = tasks.submit(() -> mvc.perform(delete(firstRepresentative).with(ownJwt))
                    .andExpect(status().isNoContent()));
            var select = tasks.submit(() -> mvc.perform(put(secondRepresentative).with(ownJwt))
                    .andExpect(status().isNoContent()));
            clear.get(10, TimeUnit.SECONDS);
            select.get(10, TimeUnit.SECONDS);
        }
        mvc.perform(delete(firstRepresentative).with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(get(path).with(ownJwt))
                .andExpect(jsonPath("$[0].representative").value(true))
                .andExpect(jsonPath("$[1].representative").value(false));

        String firstPath = path + "/" + firstId;
        String edit = """
                {"title": " ", "description": "  Updated draft  "}
                """;
        mvc.perform(put(firstPath).with(otherJwt).contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isNotFound());
        mvc.perform(delete(firstPath).with(otherJwt)).andExpect(status().isNotFound());
        mvc.perform(put(firstPath).with(ownJwt).contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isNoContent());
        mvc.perform(put(firstPath).with(ownJwt).contentType(MediaType.APPLICATION_JSON).content(edit))
                .andExpect(status().isNoContent());
        mvc.perform(get(firstPath).with(ownJwt))
                .andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(jsonPath("$.description").value("Updated draft"))
                .andExpect(jsonPath("$.recording.strokes[0].points[1].time").value(350.0));
        mvc.perform(get(firstPath + "/image").with(ownJwt)).andExpect(content().bytes(bytes));

        UUID untitled = upload(owner, ImagePurpose.SIGNATURE, true, false);
        var untitledResult = mvc.perform(post(path).with(ownJwt).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"imageKey":"%s","representative":true,"recording":%s}
                                """.formatted(untitled, recording)))
                .andExpect(status().isCreated()).andReturn();
        Number untitledId = JsonPath.read(untitledResult.getResponse().getContentAsString(), "$.id");
        String untitledPath = path + "/" + untitledId;
        mvc.perform(get(untitledPath).with(ownJwt)).andExpect(jsonPath("$.title").doesNotExist());
        mvc.perform(delete(untitledPath).with(ownJwt)).andExpect(status().isNoContent());
        mvc.perform(get(untitledPath).with(ownJwt)).andExpect(status().isNotFound());
        mvc.perform(get(untitledPath + "/image").with(ownJwt)).andExpect(status().isNotFound());
        mvc.perform(get(path).with(ownJwt)).andExpect(jsonPath("$[?(@.representative == true)]", hasSize(0)));
        mvc.perform(get("/api/v1/member/summary").with(ownJwt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities.length()").value(5))
                .andExpect(jsonPath("$.recentActivities[0].type").value("PERSONAL_SIGNATURE_DELETED"))
                .andExpect(jsonPath("$.recentActivities[1].type").value("PERSONAL_SIGNATURE_SAVED_AS_REPRESENTATIVE"))
                .andExpect(jsonPath("$.recentActivities[2].type").value("PERSONAL_SIGNATURE_UPDATED"))
                .andExpect(jsonPath("$.recentActivities[3].type").value("REPRESENTATIVE_SIGNATURE_SET"));
    }

    @Test
    void signatureImageCleanupRetainsPersonalImages() throws Exception {
        Long owner = createMember("personal-signature-cleanup");
        UUID kept = upload(owner, ImagePurpose.SIGNATURE, true, false);
        doNothing().when(signatureStorage).promote(anyString(), anyString());
        mvc.perform(post("/api/v1/me/signatures").with(jwt().jwt(token -> token.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"imageKey":"%s","title":"Cleanup","recording":{"version":1,"strokes":[
                                  {"pen":{"color":"#000000","width":5},"points":[{"x":10,"y":20,"time":0}]}]}}
                                """.formatted(kept)))
                .andExpect(status().isCreated());

        String keepKey = "signatures/" + kept;
        String deleteKey = "signatures/" + UUID.randomUUID();
        Instant past = Instant.now().minusSeconds(3 * 86400);
        doAnswer(invocation -> {
            Consumer<S3Object> consumer = invocation.getArgument(1);
            consumer.accept(S3Object.builder().key(keepKey).lastModified(past).build());
            consumer.accept(S3Object.builder().key(deleteKey).lastModified(past).build());
            return null;
        }).when(signatureStorage).forEachObject(eq("signatures/"), any());
        doNothing().when(signatureStorage).delete(deleteKey);

        giftImages.deleteUnreferencedImages();

        verify(signatureStorage, never()).delete(keepKey);
        verify(signatureStorage).delete(deleteKey);
    }

    private Long createMember(String nickname) {
        return members.save(new Member(nickname + "@example.com", "password", nickname)).getId();
    }

    private UUID upload(Long owner, ImagePurpose purpose, boolean verified, boolean expired) {
        Instant issued = Instant.now().minusSeconds(expired ? 3600 : 1);
        var upload = uploads.save(new ImageUpload(UUID.randomUUID(), owner, purpose, "image/png", 100,
                issued, issued.plusSeconds(1800)));
        if (verified) {
            assertThat(uploads.markVerified(upload.getId(), owner, issued)).isEqualTo(1);
        }
        return upload.getId();
    }

    private ResultActions updateProfile(Long owner, UUID key, String nickname) throws Exception {
        String payload = """
                {"nickname":"%s","profileImageKey":%s}
                """.formatted(nickname, key == null ? "null" : "\"" + key + "\"");
        return mvc.perform(put("/api/v1/member/profile").with(jwt().jwt(token -> token.subject(owner.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(payload));
    }

    private static byte[] png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return bytes.toByteArray();
    }
}
