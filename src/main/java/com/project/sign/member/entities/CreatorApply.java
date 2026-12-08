package com.project.sign.member.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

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
    private String decisionReason;

    private Instant rejectionAcknowledgedAt;

    public CreatorApply(Member member, String name, String homepage, String email) {
        this.member = member;
        this.name = name;
        this.homepage = homepage;
        this.email = email;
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
    }
}
