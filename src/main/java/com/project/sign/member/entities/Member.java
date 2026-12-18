package com.project.sign.member.entities;

import com.project.sign.security.errors.ForbiddenException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "members",
        indexes = {
                @Index(
                        name = "idx_members_created_at",
                        columnList = "created_at DESC"
                )
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class Member {
    public static final int MAX_NICKNAME_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    private String hashPassword;

    @Column(name = "google_sub", unique = true)
    private String googleSubject;

    @Column(nullable = false)
    private String nickname;

    private UUID profileImageKey;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private Role role;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    private Instant deletedAt;

    private Boolean allowSign;

    @Column(nullable = false)
    private boolean creatorVerified;

    public Member(String email, String hashPassword, String nickname) {
        this.email = email.toLowerCase(Locale.ROOT);
        this.hashPassword = hashPassword;
        this.nickname = nickname;
        this.role = Role.USER;
        this.allowSign = false;
        this.creatorVerified = false;
        this.deletedAt = null;
    }

    public String passwordHash() {
        return hashPassword;
    }

    public static Member fromGoogle(String email, String googleSubject, String nickname) {
        Member member = new Member(email, null, nickname);
        member.googleSubject = googleSubject;
        return member;
    }

    public boolean hasRole(Role target, String message) {
        if (this.role != target) {
            throw new ForbiddenException(message);
        }
        return true;
    }
    public boolean hasRole(Role target) {
        return hasRole(target, "권한이 없습니다.");
    }

    // 사인 신청 변경
    public void changeAllowSign(Boolean allow){
        this.allowSign = allow;
    }
    public void updateProfile(String nickname, UUID profileImageKey) {
        this.nickname = nickname;
        if (profileImageKey != null) {
            this.profileImageKey = profileImageKey;
        }
    }
    public void demoteCreator() {
        this.role = Role.USER;
        this.allowSign = false;
        this.creatorVerified = false;
    }

    public void approveCreator(String nickname) {
        this.nickname = nickname;
        this.role = Role.CREATOR;
        this.creatorVerified = true;
    }

    // 사인 신청 허용 여부 변경 메서드

}
