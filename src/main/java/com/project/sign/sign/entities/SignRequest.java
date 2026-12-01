package com.project.sign.sign.entities;

import com.project.sign.member.entities.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * 유저가 크리에이터 에게 사인을 요청 하는 엔티티
 * - PK
 * - 요청 멤버
 * - 크리에이터 멤버
 * - 받는 사람 이름
 * - 사인에 넣을 문구
 * - 크리에이터 에게 보내는 메시지
 * - 요청일
 */
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class SignRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fan_id", nullable = false)
    private Member fan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private Member creator;

    @CreationTimestamp
    private Instant createdAt;

    private String nickname;
    private String cheerLetter;
    private String fanLetter;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private Status status;

    public SignRequest(
            Member fan,
            Member creator,
            String nickname,
            String cheerLetter,
            String fanLetter
    ) {
        this.fan = fan;
        this.creator = creator;
        this.nickname = nickname;
        this.cheerLetter = cheerLetter;
        this.fanLetter = fanLetter;
        this.status = Status.PENDING;
    }

    public void changeStatus(Status status){
        this.status = status;
    }

    public boolean isEqualsCreator(Member creator){
        return this.creator.getId().equals(creator.getId());
    }
}
