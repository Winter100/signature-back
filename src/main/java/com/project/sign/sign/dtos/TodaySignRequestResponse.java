package com.project.sign.sign.dtos;

import com.project.sign.member.entities.Role;

import java.time.Instant;

public record TodaySignRequestResponse(SubmittedRequest request) {
    public record SubmittedRequest(
            Long id,
            Creator creator,
            String nickname,
            String signInscription,
            String messageToCreator,
            Instant createdAt
    ) {
    }

    public record Creator(Long id, String nickname, Role role) {
    }
}
