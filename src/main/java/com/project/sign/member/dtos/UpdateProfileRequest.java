package com.project.sign.member.dtos;

import com.project.sign.member.entities.Member;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateProfileRequest(
        @Size(max = Member.MAX_NICKNAME_LENGTH) String nickname,
        UUID profileImageKey
) {
}
