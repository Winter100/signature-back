package com.project.sign.sign.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "personal_signature", uniqueConstraints =
        @UniqueConstraint(name = "uk_personal_signature_representative", columnNames = {"owner_id", "representative"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PersonalSignature {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long ownerId;

    @Column(nullable = false, unique = true)
    private UUID imageKey;

    @Column(length = 50)
    private String title;

    @Column(length = 255)
    private String description;

    @Column(columnDefinition = "text")
    private String recording;

    @Column(nullable = false)
    private Instant createdAt;

    // NULL allows multiple ordinary signatures, TRUE can occur once per owner.
    private Boolean representative;

    public PersonalSignature(Long ownerId, UUID imageKey, String recording, String title, String description) {
        this.ownerId = ownerId;
        this.imageKey = imageKey;
        this.recording = recording;
        this.title = title;
        this.description = description;
        this.createdAt = Instant.now();
    }

    public void updateMetadata(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public void clearRepresentative() {
        this.representative = null;
    }
}
