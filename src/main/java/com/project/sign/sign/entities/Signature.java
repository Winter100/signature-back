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

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private Member creator;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private Member owner;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
    private Instant deletedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private List<Point> drawing_path;

    private String message;
    private String signImage;
    private String description;

    private boolean publicStatus;

    public Signature(String message, Member creator, Member owner, String image, List<Point> path){
        this.message = message;
        this.publicStatus = false;
        this.creator = creator;
        this.owner = owner;
        this.signImage = image;
        this.drawing_path = path;
    }

    /**
     * Todo 메서드
     * 1. 공개 여부 수정
     * 2. 제목 및 설명 수정 (사인은 수정 불가)
     */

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
