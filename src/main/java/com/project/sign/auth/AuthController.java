package com.project.sign.auth;

import com.project.sign.auth.dto.*;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    public static final String LOGIN_PATH = "/api/v1/auth/login";
    public static final String REGISTER_PATH = "/api/v1/auth/register";
    public static final String REFRESH_PATH = "/api/v1/auth/refresh";
    private static final String REFRESH_COOKIE_NAME = "refreshToken";

    private final AuthService authService;
    private final boolean secureRefreshCookie;

    public AuthController(AuthService authService,
                          @Value("${app.auth.refresh-cookie-secure:true}") boolean secureRefreshCookie) {
        this.authService = authService;
        this.secureRefreshCookie = secureRefreshCookie;
    }

    @PostMapping(path = LOGIN_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AuthResult> login(@Valid @RequestBody LoginRequest request) {
        AuthService.LoginResult result = authService.login(request.email(), request.password());
        ResponseCookie refreshCookie = ResponseCookie.from(REFRESH_COOKIE_NAME, result.refreshToken())
                .httpOnly(true)
                .secure(secureRefreshCookie)
                .sameSite(secureRefreshCookie ? "None" : "Lax")
                .path(REFRESH_PATH)
                .maxAge(result.response().refreshExpiresIn())
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .cacheControl(CacheControl.noStore())
                .body(AuthResult.from(result.response()));
    }

    @PostMapping(REGISTER_PATH)
    ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        Long memberId = authService.register(request.email(), request.password(), request.nickname());
        return ResponseEntity.status(HttpStatus.CREATED).body(new RegisterResponse(memberId));
    }

    @PostMapping(path = REFRESH_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AuthService.AccessTokenResult> refresh(
            @CookieValue(name = REFRESH_COOKIE_NAME, required = false) String refreshToken) {
        AuthService.AccessTokenResult result = authService.refresh(refreshToken);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
