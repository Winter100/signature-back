package com.project.sign.storage.service;

import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.PlatformRepository;
import com.project.sign.storage.entities.ImageDeletion;
import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import com.project.sign.storage.repository.ImageDeletionRepository;
import com.project.sign.storage.repository.ImageUploadRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Predicate;

import static com.project.sign.member.MemberImageUrls.PROFILE_OBJECT_PREFIX;
import static com.project.sign.member.MemberImageUrls.PLATFORM_OBJECT_PREFIX;

@Service
@RequiredArgsConstructor
public class MemberImageStorage {
    private static final Logger log = LoggerFactory.getLogger(MemberImageStorage.class);
    private static final String DELETION_ZONE = "Asia/Seoul";
    private final ObjectProvider<R2Storage> storage;
    private final ImageUploadRepository uploads;
    private final MemberRepository members;
    private final PlatformRepository platforms;
    private final ImageDeletionRepository deletions;
    private final TransactionTemplate transactions;

    public record Image(String contentType, byte[] bytes) {
        public ResponseEntity<byte[]> response() {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .contentType(MediaType.parseMediaType(contentType))
                    .header("X-Content-Type-Options", "nosniff").body(bytes);
        }
    }

    public void prepare(Long ownerId, UUID key) {
        prepare(ownerId, key, ImagePurpose.PROFILE, PROFILE_OBJECT_PREFIX);
    }

    public void preparePlatformMark(Long ownerId, UUID key) {
        prepare(ownerId, key, ImagePurpose.PLATFORM_MARK, PLATFORM_OBJECT_PREFIX);
    }

    private void prepare(Long ownerId, UUID key, ImagePurpose purpose, String prefix) {
        var upload = uploads.findByIdAndOwnerId(key, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "업로드 키를 찾을 수 없습니다."));
        if (upload.getPurpose() != purpose || upload.getStatus() == ImageUpload.Status.PENDING) {
            throw invalidUpload();
        }
        // The locked member check decides whether an attached key is still current.
        if (upload.getStatus() == ImageUpload.Status.ATTACHED) {
            return;
        }
        if (!Instant.now().isBefore(upload.getExpiresAt())) {
            throw new ResponseStatusException(HttpStatus.GONE, "업로드 사용 기한이 지났습니다.");
        }
        requireStorage().promote(upload.getObjectKey(), prefix + key);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void attach(Long ownerId, UUID key) {
        attach(ownerId, key, ImagePurpose.PROFILE);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void attachPlatformMark(Long ownerId, UUID key) {
        attach(ownerId, key, ImagePurpose.PLATFORM_MARK);
    }

    private void attach(Long ownerId, UUID key, ImagePurpose purpose) {
        if (uploads.markAttached(key, ownerId, purpose, Instant.now()) != 1) {
            throw invalidUpload();
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void scheduleDeletion(UUID key) {
        scheduleDeletion(key, PROFILE_OBJECT_PREFIX);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void schedulePlatformMarkDeletion(UUID key) {
        scheduleDeletion(key, PLATFORM_OBJECT_PREFIX);
    }

    private void scheduleDeletion(UUID key, String prefix) {
        if (key == null) {
            return;
        }
        String objectKey = prefix + key;
        if (!deletions.existsById(objectKey)) {
            Instant removedAt = Instant.now();
            deletions.save(new ImageDeletion(objectKey, removedAt, firstDeletionAt(removedAt)));
        }
    }

    static Instant firstDeletionAt(Instant removedAt) {
        Instant earliest = removedAt.plus(Duration.ofDays(1));
        Instant midnight = earliest.atZone(ZoneId.of(DELETION_ZONE)).toLocalDate()
                .atStartOfDay(ZoneId.of(DELETION_ZONE)).toInstant();
        return earliest.equals(midnight) ? midnight : nextMidnight(earliest);
    }

    private static Instant nextMidnight(Instant instant) {
        ZoneId zone = ZoneId.of(DELETION_ZONE);
        return instant.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
    }

    @Scheduled(cron = "0 0 0 * * *", zone = DELETION_ZONE)
    void deleteDueImages() {
        deleteDueImages(Clock.systemUTC());
    }

    void deleteDueImages(Clock clock) {
        R2Storage r2 = storage.getIfAvailable();
        if (r2 == null) {
            return;
        }
        Instant cutoff = clock.instant();
        for (String key : deletions.findDueKeys(cutoff)) {
            transactions.executeWithoutResult(status -> deletions.findForUpdate(key)
                    .filter(deletion -> deletion.isDue(cutoff))
                    .ifPresent(deletion -> deleteReservedImage(r2, deletion, clock)));
        }
    }

    private void deleteReservedImage(R2Storage r2, ImageDeletion deletion, Clock clock) {
        String objectKey = deletion.getObjectKey();
        if (referencesImage(objectKey, PROFILE_OBJECT_PREFIX, members::existsByProfileImageKey)
                || referencesImage(objectKey, PLATFORM_OBJECT_PREFIX, platforms::existsByImageKey)) {
            deletion.deferUntil(nextMidnight(clock.instant()));
            return;
        }
        try {
            r2.delete(objectKey);
        } catch (SdkException exception) {
            deletion.recordFailure(nextMidnight(clock.instant()));
            log.warn("R2 image deletion failed for {} (failure {})", objectKey, deletion.getFailureCount(), exception);
            return;
        }
        deletion.markDeleted(clock.instant());
    }

    private boolean referencesImage(String objectKey, String prefix, Predicate<UUID> referenced) {
        return objectKey.startsWith(prefix) && referenced.test(UUID.fromString(objectKey.substring(prefix.length())));
    }

    public Image read(UUID key) {
        if (!members.existsByProfileImageKeyAndDeletedAtIsNull(key)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return requireStorage().readPermanent(PROFILE_OBJECT_PREFIX + key);
    }

    public Image readPlatformMark(UUID key) {
        if (!platforms.existsByImageKey(key)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return requireStorage().readPermanent(PLATFORM_OBJECT_PREFIX + key);
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT24H")
    void deleteUnreferencedImages() {
        R2Storage r2 = storage.getIfAvailable();
        if (r2 == null) {
            return;
        }
        Instant cutoff = Instant.now().minus(Duration.ofDays(2));
        deleteUnreferencedImages(r2, cutoff, PROFILE_OBJECT_PREFIX, members::existsByProfileImageKey);
        deleteUnreferencedImages(r2, cutoff, PLATFORM_OBJECT_PREFIX, platforms::existsByImageKey);
    }

    private void deleteUnreferencedImages(R2Storage r2, Instant cutoff, String prefix, Predicate<UUID> referenced) {
        r2.forEachObject(prefix, object -> {
            String suffix = object.key().substring(prefix.length());
            if (!object.lastModified().isBefore(cutoff) || !suffix.matches("[0-9a-f-]{36}")) {
                return;
            }
            UUID key;
            try {
                key = UUID.fromString(suffix);
            } catch (IllegalArgumentException e) {
                return;
            }
            if (!referenced.test(key) && !deletions.existsById(object.key())) {
                try {
                    r2.delete(object.key());
                } catch (SdkException e) {
                    log.warn("R2 image deletion will be retried for {}", key, e);
                }
            }
        });
    }

    private R2Storage requireStorage() {
        R2Storage r2 = storage.getIfAvailable();
        if (r2 == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "이미지 저장소를 사용할 수 없습니다.");
        }
        return r2;
    }

    private static ResponseStatusException invalidUpload() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "사용할 수 없는 이미지 업로드 키입니다.");
    }
}
