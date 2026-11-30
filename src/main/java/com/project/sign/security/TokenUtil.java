package com.project.sign.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Objects;

public class TokenUtil {

    public static Long parseId(Jwt jwt) {
        try {
            return Long.parseLong(Objects.requireNonNull(jwt.getSubject()));
        } catch (Exception e) {
            throw new IllegalArgumentException("JWT를 찾을 수 없습니다.");
        }
    }
}
