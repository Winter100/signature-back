package com.project.sign.storage.service;

import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.sign.repository.PersonalSignatureRepository;
import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import com.project.sign.storage.repository.ImageUploadRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class SignatureImageStorage {
    static final String OBJECT_PREFIX = "signatures/";
    private static final Logger log = LoggerFactory.getLogger(SignatureImageStorage.class);

    private final ObjectProvider<R2Storage> storage;
    private final ImageUploadRepository uploads;
    private final SignatureRepository signatures;
    private final PersonalSignatureRepository personalSignatures;

    public SignatureImageStorage(@Qualifier("signatureR2Storage") ObjectProvider<R2Storage> storage,
                                 ImageUploadRepository uploads, SignatureRepository signatures, PersonalSignatureRepository personalSignatures) {
        this.storage = storage;
        this.uploads = uploads;
        this.signatures = signatures;
        this.personalSignatures = personalSignatures;
    }

    /** 업로드한 사인 이미지를 연결할 수 있도록 준비합니다. */
    public void prepare(Long ownerId, UUID key) {
        ImageUpload upload = uploads.findByIdAndOwnerId(key, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "업로드 키를 찾을 수 없습니다."));
        if (upload.getPurpose() != ImagePurpose.SIGNATURE || upload.getStatus() != ImageUpload.Status.VERIFIED) {
            throw invalidUpload();
        }
        if (!Instant.now().isBefore(upload.getExpiresAt())) {
            throw new ResponseStatusException(HttpStatus.GONE, "업로드 사용 기한이 지났습니다.");
        }
        requireStorage().promote(upload.getObjectKey(), OBJECT_PREFIX + key);
    }

    /** 검증된 사인 이미지 업로드를 연결 상태로 표시합니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void attach(Long ownerId, UUID key) {
        if (uploads.markAttached(key, ownerId, ImagePurpose.SIGNATURE, Instant.now()) != 1) {
            throw invalidUpload();
        }
    }

    /** 소유한 보관 사인의 이미지를 저장소에서 읽습니다. */
    public MemberImageStorage.Image read(Long ownerId, Long signatureId) {
        UUID key = signatures.findOwnedImageKey(signatureId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return readGiftImage(key);
    }

    /** 키로 선물 사인 이미지를 저장소에서 읽습니다. */
    public MemberImageStorage.Image readGiftImage(UUID key) {
        return requireStorage().readPermanent(OBJECT_PREFIX + key);
    }

    /** 소유한 개인 사인의 이미지를 저장소에서 읽습니다. */
    public MemberImageStorage.Image readPersonal(Long ownerId, Long signatureId) {
        UUID key = personalSignatures.findOwnedImageKey(signatureId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return requireStorage().readPermanent(OBJECT_PREFIX + key);
    }

    /** 오래된 미참조 사인 이미지를 정리합니다. */
    @Scheduled(cron = "${storage.r2.unreferenced-cleanup-cron:-}", zone = "Asia/Seoul")
    void deleteUnreferencedImages() {
        R2Storage r2 = storage.getIfAvailable();
        if (r2 == null) return;

        Instant cutoff = Instant.now().minus(Duration.ofDays(2));
        r2.forEachObject(OBJECT_PREFIX, object -> {
            if (!object.lastModified().isBefore(cutoff)) return;

            UUID key;
            try {
                key = UUID.fromString(object.key().substring(OBJECT_PREFIX.length()));
            } catch (IllegalArgumentException e) {
                return;
            }
            if (!object.key().equals(OBJECT_PREFIX + key) || signatures.existsByImageKey(key)
                    || personalSignatures.existsByImageKey(key)) return;

            try {
                r2.delete(object.key());
            } catch (SdkException e) {
                log.warn("event=storage.r2.delete_retry job=unreferenced_signature_image_cleanup exceptionType={}",
                        e.getClass().getSimpleName());
            }
        });
    }

    /** 사인 이미지 저장소가 설정되어 있는지 확인합니다. */
    private R2Storage requireStorage() {
        R2Storage r2 = storage.getIfAvailable();
        if (r2 == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "이미지 저장소를 사용할 수 없습니다.");
        }
        return r2;
    }

    /** 잘못된 사인 이미지 업로드를 나타내는 예외를 생성합니다. */
    private static ResponseStatusException invalidUpload() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "사용할 수 없는 사인 이미지 키입니다.");
    }
}
