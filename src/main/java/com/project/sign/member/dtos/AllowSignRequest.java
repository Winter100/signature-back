package com.project.sign.member.dtos;

import jakarta.validation.constraints.NotNull;

public record AllowSignRequest(
        @NotNull
        Boolean apply
) {
}
