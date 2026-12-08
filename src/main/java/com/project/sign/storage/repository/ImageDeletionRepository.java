package com.project.sign.storage.repository;

import com.project.sign.storage.entities.ImageDeletion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ImageDeletionRepository extends JpaRepository<ImageDeletion, String> {
    @Query("""
            select d.objectKey from ImageDeletion d
            where d.deletedAt is null and d.nextAttemptAt <= :now
            order by d.nextAttemptAt, d.objectKey
            """)
    List<String> findDueKeys(Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from ImageDeletion d where d.objectKey = :objectKey")
    Optional<ImageDeletion> findForUpdate(String objectKey);
}
