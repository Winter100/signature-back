package com.project.sign.member;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.Locale;


/**
 * 필요한 데이터
 * id
 * 이메일
 * 해쉬 패스워드
 * 닉네임
 * 프로필 이미지
 * 생성일
 * 수정일
 * 삭제일
 * Role
 *
 * Todo
 * 크리에이터와 일반 유저 나누기
 * 사인 받을지 안받을지 선택 가능하게 하기
 */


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

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String hashPassword;

    @Column(nullable = false, unique = true)
    private String nickname;

    private String profileImage;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private Role role;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    private Instant deletedAt;

    private Boolean acceptSign;

    public Member(String email, String hashPassword, String nickname){
        this.email = email.toLowerCase(Locale.ROOT);
        this.hashPassword = hashPassword;
        this.nickname = nickname;
        this.role = Role.USER;
        this.acceptSign = false;
    }

    public String passwordHash() {
        return hashPassword;
    }

    // 프로필 이미지 변경 메서드
    // 이메일이 같은지 검증 메서드
    // Role 변경 메서드
    // 사인 신청 허용 여부 변경 메서드

}
