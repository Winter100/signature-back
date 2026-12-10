package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;

import java.util.List;

public record AllowSignCreatorResponse(
        Long id,
        String nickname,
        String profileImage,
        Role role,
        List<String> platforms,
        List<CreatorPlatformResponse> platformDetails
) {
}
