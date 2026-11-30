package com.project.sign.member.dtos;

import jakarta.validation.constraints.NotBlank;

public record AllowSignRequest(
        @NotBlank
        Boolean apply
) {
}
