package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;

public record AllowSignCreatorResponse(
        Long id,
        String nickname,
        String profileImage,
        Role role
) {
}
