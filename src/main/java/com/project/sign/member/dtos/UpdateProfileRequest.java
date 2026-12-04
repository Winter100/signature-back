package com.project.sign.member.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateProfileRequest(
        @NotBlank @Size(max = 255) String nickname,
        UUID profileImageKey
) {
}
