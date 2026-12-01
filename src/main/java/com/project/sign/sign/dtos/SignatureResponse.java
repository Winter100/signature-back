package com.project.sign.sign.dtos;

import java.time.Instant;

public record SignatureResponse(
        Long id,
        String image,
        String description,
        Instant createdAt,
        Instant updatedAt,
        Boolean publicStatus
) {

    public static SignatureResponse from(
            Long id,
            String image,
            String description,
            Instant createdAt,
            Instant updatedAt,
            Boolean publicStatus
    ) {
        return new SignatureResponse(
                id,
                image,
                description,
                createdAt,
                updatedAt,
                publicStatus
        );
    }
}
