package com.project.sign.member.dtos;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record CreatorApplyRequest(
        @NotBlank(message = "크리에이터 이름을 입력해주세요")
        String name,

        @NotBlank(message = "대표 주소를 입력해주세요")
        String homepage,

        @Email
        String email
) {
}
