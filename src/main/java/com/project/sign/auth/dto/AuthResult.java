package com.project.sign.auth.dto;

import com.project.sign.member.dtos.SimpleMemberResponse;

public record AuthResult(String accessToken, Long expiresIn, SimpleMemberResponse simpleMember) {

    public static AuthResult from(LoginResponse loginResponse, SimpleMemberResponse simpleMember) {
        return new AuthResult(loginResponse.accessToken(), loginResponse.expiresIn(), simpleMember);
    }
}
