package com.project.sign.storage.service;

import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.entities.Role;
import com.project.sign.storage.dtos.ImageUploadResponse;
import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import com.project.sign.storage.repository.ImageUploadRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnProperty("storage.r2.bucket")
public class ImageUploadService {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int PLATFORM_MARK_MAX_BYTES = 512 * 1024;
    private static final String PNG = "image/png";
    private static final String JPEG = "image/jpeg";

    private final MemberRepository members;
    private final ImageUploadRepository uploads;
    private final R2Storage profileStorage;
    private final ObjectProvider<R2Storage> signatureStorage;

    public ImageUploadService(MemberRepository members, ImageUploadRepository uploads, R2Storage profileStorage,
                              @Qualifier("signatureR2Storage") ObjectProvider<R2Storage> signatureStorage) {
        this.members = members;
        this.uploads = uploads;
        this.profileStorage = profileStorage;
        this.signatureStorage = signatureStorage;
    }

    public ImageUploadResponse issue(Long ownerId, ImagePurpose purpose, String contentType, long length) {
        requireUploadRole(ownerId, purpose);
        int maxBytes = purpose == ImagePurpose.PLATFORM_MARK ? PLATFORM_MARK_MAX_BYTES : MAX_BYTES;
        if ((!PNG.equals(contentType) && !(purpose != ImagePurpose.SIGNATURE && JPEG.equals(contentType)))
                || length < 1 || length > maxBytes) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "업로드 형식 또는 크기가 올바르지 않습니다.");
        }
        var now = Instant.now();
        var upload = new ImageUpload(UUID.randomUUID(), ownerId, purpose, contentType, length,
                now, now.plus(Duration.ofMinutes(30)));
        var signed = storageFor(purpose).presign(upload);
        uploads.save(upload);
        return new ImageUploadResponse(upload.getId(), signed.url().toExternalForm(),
                Map.of("Content-Type", contentType, "If-None-Match", "*"), signed.expiration());
    }

    public void complete(Long ownerId, UUID key) {
        ImageUpload upload = findUnexpired(ownerId, key);
        requireUploadRole(ownerId, upload.getPurpose());
        if (upload.getStatus() != ImageUpload.Status.PENDING) {
            return;
        }
        storageFor(upload.getPurpose()).verifyMetadata(upload);
        if (upload.getPurpose() == ImagePurpose.PLATFORM_MARK) {
            var image = profileStorage.readPermanent(upload.getObjectKey());
            if (!matchesPlatformFormat(image.contentType(), image.bytes())) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "PNG 또는 JPEG 이미지가 아닙니다.");
            }
        }
        if (uploads.markVerified(key, ownerId, Instant.now()) == 0) {
            // A competing completion may already have committed.
            if (findUnexpired(ownerId, key).getStatus() == ImageUpload.Status.PENDING) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "업로드 검증을 다시 시도해 주세요.");
            }
        }
    }

    @Scheduled(fixedDelayString = "PT1H")
    void purgeRecords() {
        uploads.deleteExpiredRecords(Instant.now().minus(Duration.ofDays(2)));
    }

    private R2Storage storageFor(ImagePurpose purpose) {
        if (purpose != ImagePurpose.SIGNATURE) return profileStorage;
        R2Storage storage = signatureStorage.getIfAvailable();
        if (storage == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "비공개 사인 이미지 저장소를 사용할 수 없습니다.");
        }
        return storage;
    }

    private void requireUploadRole(Long ownerId, ImagePurpose purpose) {
        var member = members.findByIdAndDeletedAtIsNull(ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "활성 회원만 업로드할 수 있습니다."));
        if (purpose == ImagePurpose.PLATFORM_MARK && member.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자만 플랫폼 마크를 업로드할 수 있습니다.");
        }
    }

    private boolean matchesPlatformFormat(String contentType, byte[] bytes) {
        if (bytes.length < 8 || bytes.length > PLATFORM_MARK_MAX_BYTES) return false;
        if (JPEG.equals(contentType)) {
            return bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xd8 && bytes[2] == (byte) 0xff;
        }
        return PNG.equals(contentType) && java.nio.ByteBuffer.wrap(bytes).getLong() == 0x89504e470d0a1a0aL;
    }

    private ImageUpload findUnexpired(Long ownerId, UUID key) {
        var upload = uploads.findByIdAndOwnerId(key, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "업로드 키를 찾을 수 없습니다."));
        if (!Instant.now().isBefore(upload.getExpiresAt())) {
            throw new ResponseStatusException(HttpStatus.GONE, "업로드 완료 기한이 지났습니다.");
        }
        return upload;
    }

}
