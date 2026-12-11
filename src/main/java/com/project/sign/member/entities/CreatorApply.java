package com.project.sign.member.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Getter
@Table(name = "creator_apply")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreatorApply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplyStatus status;

    private Instant createdAt;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String homepage;

    private String email;

    @Column(length = 500)
    private String introduction;

    private Instant canceledAt;
    private Instant firstViewedAt;

    @Column(length = 500)
    private String decisionReason;
    private Instant decidedAt;

    private Instant rejectionAcknowledgedAt;

    public CreatorApply(Member member, String name, String homepage, String email, String introduction) {
        this.member = member;
        this.name = name;
        this.homepage = homepage;
        this.email = email;
        this.introduction = introduction;
        this.status = ApplyStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public void acknowledgeRejection() {
        if (rejectionAcknowledgedAt == null) {
            rejectionAcknowledgedAt = Instant.now();
        }
    }

    public void recordDecision(ApplyStatus decision, String reason) {
        this.status = decision;
        this.decisionReason = reason;
        this.decidedAt = Instant.now();
    }

    public void cancel() {
        this.status = ApplyStatus.CANCELED;
        this.canceledAt = Instant.now();
    }

    public void markViewed() {
        if (status == ApplyStatus.PENDING && firstViewedAt == null) {
            firstViewedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        }
    }
}
