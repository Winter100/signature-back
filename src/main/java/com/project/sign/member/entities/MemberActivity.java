package com.project.sign.member.entities;

import com.project.sign.member.dtos.RecentActivity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "member_activity", indexes = @Index(name = "idx_member_activity_recent",
        columnList = "member_id, occurred_at DESC, id DESC"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 48)
    private RecentActivity.Type type;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public MemberActivity(Long memberId, RecentActivity.Type type) {
        this.memberId = memberId;
        this.type = type;
        this.occurredAt = Instant.now();
    }
}
