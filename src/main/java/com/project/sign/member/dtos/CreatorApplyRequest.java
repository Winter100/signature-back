package com.project.sign.member.dtos;

import com.project.sign.member.entities.Member;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreatorApplyRequest(
        @NotBlank(message = "크리에이터 이름을 입력해주세요")
        @Size(max = Member.MAX_NICKNAME_LENGTH)
        String name,

        @NotBlank(message = "대표 주소를 입력해주세요")
        String homepage,

        @Email
        String email,

        @Size(max = 500)
        String introduction
) {
    public CreatorApplyRequest {
        if (name != null) {
            name = name.strip();
        }
    }
}
