package com.project.sign.storage.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "storage_image_upload")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ImageUpload {
    public enum Status { PENDING, VERIFIED, ATTACHED }

    @Id
    private UUID id;
    @Column(nullable = false, unique = true)
    private String objectKey;
    @Column(nullable = false)
    private Long ownerId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ImagePurpose purpose;
    @Column(nullable = false, length = 32)
    private String contentType;
    @Column(nullable = false)
    private long contentLength;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;
    @Column(nullable = false)
    private Instant issuedAt;
    @Column(nullable = false)
    private Instant expiresAt;
    private Instant verifiedAt;

    public ImageUpload(UUID id, Long ownerId, ImagePurpose purpose, String contentType,
                       long contentLength, Instant issuedAt, Instant expiresAt) {
        this.id = id;
        this.objectKey = "staging/" + id;
        this.ownerId = ownerId;
        this.purpose = purpose;
        this.contentType = contentType;
        this.contentLength = contentLength;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.status = Status.PENDING;
    }
}
