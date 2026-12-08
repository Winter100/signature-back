package com.project.sign.storage.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "storage_image_delete")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ImageDeletion {
    @Id
    @Column(name = "object_key")
    private String objectKey;

    @Column(nullable = false)
    private Instant removedAt;

    @Column(nullable = false)
    private Instant nextAttemptAt;

    @Column(nullable = false)
    private long failureCount;

    private Instant deletedAt;

    public ImageDeletion(String objectKey, Instant removedAt, Instant nextAttemptAt) {
        this.objectKey = objectKey;
        this.removedAt = removedAt;
        this.nextAttemptAt = nextAttemptAt;
    }

    public boolean isDue(Instant now) {
        return deletedAt == null && !nextAttemptAt.isAfter(now);
    }

    public void deferUntil(Instant nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public void recordFailure(Instant nextAttemptAt) {
        failureCount++;
        deferUntil(nextAttemptAt);
    }

    public void markDeleted(Instant now) {
        deletedAt = now;
    }
}
