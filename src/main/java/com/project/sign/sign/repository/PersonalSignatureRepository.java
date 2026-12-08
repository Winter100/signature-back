package com.project.sign.sign.repository;

import com.project.sign.sign.entities.PersonalSignature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PersonalSignatureRepository extends JpaRepository<PersonalSignature, Long> {
    interface Summary {
        Long getId();
        String getTitle();
        String getDescription();
        Instant getCreatedAt();
        Boolean getRepresentative();
        boolean getHasRecording();
    }

    @Query("""
            select s.id as id, s.title as title, s.description as description,
                   s.createdAt as createdAt, s.representative as representative,
                   case when s.recording is null then false else true end as hasRecording
            from PersonalSignature s where s.ownerId = :ownerId order by s.id desc
            """)
    List<Summary> findSummaries(Long ownerId);

    Optional<PersonalSignature> findByIdAndOwnerId(Long id, Long ownerId);

    @Query("select s.imageKey from PersonalSignature s where s.id = :id and s.ownerId = :ownerId")
    Optional<UUID> findOwnedImageKey(Long id, Long ownerId);

    boolean existsByImageKey(UUID imageKey);

    @Modifying
    @Query("update PersonalSignature s set s.representative = null where s.ownerId = :ownerId and s.representative = true")
    void clearRepresentative(Long ownerId);

    @Modifying
    @Query("update PersonalSignature s set s.representative = true where s.id = :id and s.ownerId = :ownerId")
    int setRepresentative(Long id, Long ownerId);
}
