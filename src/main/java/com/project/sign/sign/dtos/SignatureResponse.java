package com.project.sign.sign.dtos;

import java.time.Instant;
import java.util.UUID;

public record SignatureResponse(
        Long id,
        String image,
        UUID imageKey,
        String description,
        String message,
        Instant createdAt,
        Instant updatedAt,
        Boolean publicStatus
) {
}
