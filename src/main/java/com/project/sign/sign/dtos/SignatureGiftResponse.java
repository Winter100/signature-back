package com.project.sign.sign.dtos;

import java.time.Instant;

public record SignatureGiftResponse(
        Long id,
        String image,
        Instant createdAt,
        Instant updatedAt,
        Boolean publicStatus
) {
}
