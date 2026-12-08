package com.project.sign.sign.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record SignGiftRequest(
        @NotNull UUID imageKey,

        @Size(max = 255)
        String message
) {
}
