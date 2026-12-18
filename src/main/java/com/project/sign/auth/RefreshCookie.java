package com.project.sign.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
class RefreshCookie {
    static final String NAME = "refreshToken";

    private final boolean secure;

    RefreshCookie(@Value("${app.auth.refresh-cookie-secure:true}") boolean secure) {
        this.secure = secure;
    }

    String issue(AuthService.LoginResult result) {
        return build(result.refreshToken(), result.response().refreshExpiresIn());
    }

    String clear() {
        return build("", 0);
    }

    private String build(String value, long maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(secure ? "None" : "Lax")
                .path(AuthController.REFRESH_PATH)
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
