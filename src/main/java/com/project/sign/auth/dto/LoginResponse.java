package com.project.sign.auth.dto;

public record LoginResponse(String accessToken, String tokenType, long expiresIn,
                            String refreshToken, long refreshExpiresIn) {
}
