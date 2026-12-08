package com.project.sign.sign.entities;

import com.project.sign.member.entities.Member;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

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
@Table(
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_fan_id_creator_id_request_at",
                        columnNames = {"fan_id", "creator_id", "request_at"}
                )
        }
)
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

    @Column(name = "request_at")
    private LocalDate requestAt;

    private String nickname;
    @Column(name = "sign_inscription")
    private String signInscription;

    @Column(name = "message_to_creator")
    private String messageToCreator;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private Status status;

    public SignRequest(
            Member fan,
            Member creator,
            String nickname,
            String signInscription,
            String messageToCreator,
            LocalDate requestAt
    ) {
        this.fan = fan;
        this.creator = creator;
        this.nickname = nickname;
        this.signInscription = signInscription;
        this.messageToCreator = messageToCreator;
        this.status = Status.PENDING;
        this.requestAt = requestAt;
    }

    public void changeStatus(Status status){
        this.status = status;
    }

    public boolean isCreator(Member creator){
        return this.creator.getId().equals(creator.getId());
    }
}
