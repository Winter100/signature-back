package com.project.sign.sign.entities;

import com.project.sign.member.entities.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 시그니처
 * 본인의 사인 저장
 *
 * - 아이디 o
 * - 사인 제목 o
 * - 사인 설명 o
 * - 작성일 o
 * - 수정일 o
 * - 사인 공개 여부 o
 * -
 */
@Entity
@Table
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class Signature {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @Column(name = "creator_id", nullable = false, updatable = false)
    private Long creatorId;

    @Column(name = "creator_nickname", updatable = false)
    private String creatorNickname;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private Member owner;

    @Column(name = "nickname", nullable = false, updatable = false)
    private String recipientNickname;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
    private Instant deletedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<Point> drawing_path;

    private String message;

    @Column(columnDefinition = "text")
    private String signImage;

    @Column(name = "sign_image_key", unique = true)
    private UUID imageKey;
    private String description;

    private boolean publicStatus;

    public Signature(String recipientNickname, String message, Member creator, Member owner, String image, List<Point> path) {
        this.recipientNickname = recipientNickname;
        this.message = message;
        this.publicStatus = false;
        this.creatorId = creator.getId();
        this.creatorNickname = creator.getNickname();
        this.owner = owner;
        this.signImage = image;
        this.drawing_path = path;
    }

    /**
     * Todo 메서드
     * 1. 공개 여부 수정
     * 2. 제목 및 설명 수정 (사인은 수정 불가)
     */

    public static Signature gift(String nickname, String message, Member creator, Member owner, UUID imageKey) {
        Signature signature = new Signature(nickname, message, creator, owner, null, List.of());
        signature.imageKey = imageKey;
        return signature;
    }

    public void changePublicStatus(boolean status){
        this.publicStatus = status;
    }
    public void changeOwner(Member newOwner){
        this.owner = newOwner;
    }
    // 소유자가 사인에 남기는 메모
    public void changeDescription(String description){
        this.description = description;
    }

    public boolean isOwner(Long ownerId){
        return owner.getId().equals(ownerId);
    }
    public boolean remove() {
        // 이미 삭제된 상태라면 false 반환
        if (this.deletedAt != null) {
            throw new IllegalStateException("이미 삭제된 사인입니다.");
        }

        // 삭제 시간 기록
        this.deletedAt = Instant.now();

        return true;
    }
}
