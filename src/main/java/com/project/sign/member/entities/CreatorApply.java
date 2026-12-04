package com.project.sign.member.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "creator_apply")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreatorApply {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", unique = true)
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
}
