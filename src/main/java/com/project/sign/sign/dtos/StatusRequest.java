package com.project.sign.sign.dtos;

import com.project.sign.sign.entities.Status;
import jakarta.validation.constraints.NotNull;

public record StatusRequest(
        @NotNull(message = "조건이 맞지 않습니다.")
        Status status
) {
}
