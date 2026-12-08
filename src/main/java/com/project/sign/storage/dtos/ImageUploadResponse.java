package com.project.sign.storage.dtos;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ImageUploadResponse(
        UUID key,
        String uploadUrl,
        Map<String, String> headers,
        Instant expiresAt
) {}
