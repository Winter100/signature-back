package com.project.sign.sign.dtos;

import java.time.Instant;
import java.util.UUID;

public record StoredSignatureResponse(
        Long id,
        String image,
        UUID imageKey,
        String description,
        String message,
        Instant createdAt,
        Instant updatedAt,
        Boolean publicStatus,
        String recipientNickname,
        String creatorNickname,
        SignatureRequestResponseFanDto.SimpleMember creator
) {
}
