package com.project.sign.auth.dto;

public record AuthResult(String accessToken, Long expiresIn) {

    public static AuthResult from(LoginResponse loginResponse){
        return new AuthResult(loginResponse.accessToken(), loginResponse.expiresIn());
    }
}
