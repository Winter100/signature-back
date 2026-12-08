package com.project.sign.member.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record CreatorPlatformUpdateRequest(
        @NotNull List<@NotNull @Positive Long> lists
) {
}
