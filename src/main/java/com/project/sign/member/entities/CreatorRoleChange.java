package com.project.sign.member.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Getter
@Table(name = "creator_role_change")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreatorRoleChange {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long memberId;
    @Column(nullable = false)
    private Long administratorId;
    @Column(nullable = false)
    private String administratorNickname;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role previousRole;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role nextRole;
    @Column(nullable = false, length = 500)
    private String reason;
    @Column(nullable = false)
    private Instant changedAt;

    public CreatorRoleChange(Long memberId, Member administrator, String reason) {
        this.memberId = memberId;
        this.administratorId = administrator.getId();
        this.administratorNickname = administrator.getNickname();
        this.previousRole = Role.CREATOR;
        this.nextRole = Role.USER;
        this.reason = reason;
        this.changedAt = Instant.now();
    }
}
