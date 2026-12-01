package com.project.sign.sign.dtos;

import com.project.sign.sign.entities.Status;

import java.time.Instant;

public record SignatureRequestResponseDto(
        Long id,
        SimpleMember fan,
        SimpleMember creator,
        String nickname,
        String cheerLetter,
        String fanLetter,
        Status status,
        Instant createdAt
) {
    public SignatureRequestResponseDto(
            Long id,
            Long fanId, String fanNickname, String fanProfileImage,
            Long creatorId, String creatorNickname, String creatorProfileImage,
            String nickname, String cheerLetter, String fanLetter,
            Status status, Instant createdAt
    ) {
        this(
                id,
                new SimpleMember(fanId, fanNickname, fanProfileImage),
                new SimpleMember(creatorId, creatorNickname, creatorProfileImage),
                nickname, cheerLetter, fanLetter, status, createdAt
        );
    }

    public static record SimpleMember(
            Long id,
            String nickname,
            String profileImage
    ) {
    }
}
