package com.project.sign.sign.dtos;

import com.project.sign.sign.entities.Status;

import com.project.sign.member.entities.Role;

import java.time.Instant;

public record SignatureRequestResponseCreatorDto(
        Long id,
        SimpleMember fan,
        SimpleMember creator,
        String nickname,
        String signInscription,
        String messageToCreator,
        Status status,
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
