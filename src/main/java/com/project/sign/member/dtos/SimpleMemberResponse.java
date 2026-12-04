package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;

import java.time.Instant;

public record SimpleMemberResponse (
        Long id,
        String nickname,
        String profileImage,
        Role role,
        Instant createdAt,
        Boolean allowSign,
        boolean creatorVerified
) {
}
