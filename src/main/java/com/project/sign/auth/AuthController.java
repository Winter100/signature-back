package com.project.sign.auth;

import com.project.sign.auth.dto.*;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
    public static final String LOGOUT_PATH = REFRESH_PATH + "/logout";
    private final AuthService authService;
    private final RefreshCookie refreshCookie;

    public AuthController(AuthService authService, RefreshCookie refreshCookie) {
        this.authService = authService;
        this.refreshCookie = refreshCookie;
    }

    /** 로그인 결과를 반환하고 갱신 토큰 쿠키를 설정합니다. */
    @PostMapping(path = LOGIN_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AuthResult> login(@Valid @RequestBody LoginRequest request) {
        AuthService.LoginResult result = authService.login(request.email(), request.password());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.issue(result))
                .cacheControl(CacheControl.noStore())
                .body(AuthResult.from(result.response(), result.simpleMember()));
    }

    /** 회원 가입을 처리합니다. */
    @PostMapping(REGISTER_PATH)
    ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        Long memberId = authService.register(request.email(), request.password(), request.nickname());
        return ResponseEntity.status(HttpStatus.CREATED).body(new RegisterResponse(memberId));
    }

    /** 갱신 토큰 쿠키를 만료시킵니다. */
    @PostMapping(path = LOGOUT_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> logout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.clear())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    /** 갱신 토큰 쿠키로 새 액세스 토큰을 발급합니다. */
    @PostMapping(path = REFRESH_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AuthService.AccessTokenResult> refresh(
            @CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
        AuthService.AccessTokenResult result = authService.refresh(refreshToken);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
