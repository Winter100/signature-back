package com.project.sign.sign.entities;

import com.project.sign.sign.dtos.BackgroundDesign;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "signature_background")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SignatureBackground {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long ownerId;

    @Column(nullable = false, length = 50)
    private String title;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private BackgroundDesign design;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public SignatureBackground(Long ownerId, String title, BackgroundDesign design) {
        this.ownerId = ownerId;
        this.title = title;
        this.design = design;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void update(String title, BackgroundDesign design) {
        this.title = title;
        this.design = design;
        this.updatedAt = Instant.now();
    }
}
