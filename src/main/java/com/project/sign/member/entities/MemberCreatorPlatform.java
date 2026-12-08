package com.project.sign.member.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "member_creator_platforms",
        uniqueConstraints = @UniqueConstraint(
        name = "member_creator_platforms_member_platform_key", columnNames = {"member_id", "platform_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberCreatorPlatform {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "platform_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Platform platform;

    public MemberCreatorPlatform(Member creator, Platform platform){
        this.member = creator;
        this.platform = platform;
    }
}
