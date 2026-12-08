package com.project.sign.storage.repository;

import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.entities.ImageUpload;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface ImageUploadRepository extends JpaRepository<ImageUpload, UUID> {
    Optional<ImageUpload> findByIdAndOwnerId(UUID id, Long ownerId);

    @Transactional
    @Modifying
    @Query("""
            update ImageUpload u set u.status = VERIFIED, u.verifiedAt = :now
            where u.id = :id and u.ownerId = :ownerId and u.status = PENDING and u.expiresAt > :now
            """)
    int markVerified(UUID id, Long ownerId, Instant now);

    @Transactional
    @Modifying
    @Query("""
            update ImageUpload u set u.status = ATTACHED
            where u.id = :id and u.ownerId = :ownerId and u.purpose = :purpose
            and u.status = VERIFIED and u.expiresAt > :now
            """)
    int markAttached(UUID id, Long ownerId, ImagePurpose purpose, Instant now);

    @Transactional
    @Modifying
    @Query("delete from ImageUpload u where u.issuedAt < :cutoff and u.status <> ATTACHED")
    int deleteExpiredRecords(Instant cutoff);
}
