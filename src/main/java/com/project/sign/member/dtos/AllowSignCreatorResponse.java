package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;

import java.util.Set;

public record AllowSignCreatorResponse(
        Long id,
        String nickname,
        String profileImage,
        Role role,
        Set<String> platforms
) {
}
