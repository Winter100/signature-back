package com.project.sign.sign.dtos;

import com.project.sign.member.entities.Role;

import java.time.Instant;

public record SignatureRequestResponseFanDto(
        Long id,
        SimpleMember fan,
        SimpleMember creator,
        String nickname,
        String signInscription,
        String messageToCreator,
        Instant createdAt
) {
    public record SimpleMember(
            Long id,
            String nickname,
            String profileImage,
            Role role
    ) {
    }
}
