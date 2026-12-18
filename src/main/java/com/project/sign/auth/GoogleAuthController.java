package com.project.sign.auth;

import com.project.sign.auth.dto.AuthResult;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@ConditionalOnProperty(name = "app.auth.google.enabled", havingValue = "true")
class GoogleAuthController {
    static final String BASE = "/api/v1/auth/google";
    static final String AUTHORIZATION_BASE = BASE + "/authorization";
    static final String START = AUTHORIZATION_BASE + "/google";
    static final String CALLBACK = BASE + "/callback";
    static final String SIGNUP = BASE + "/signup";
    static final String COMPLETE = BASE + "/complete";
    static final Duration SIGNUP_LIFETIME = Duration.ofMinutes(5);
    static final String SIGNUP_ATTRIBUTE = GoogleAuthController.class.getName() + ".signup";
    static final String NEXT_ATTRIBUTE = GoogleAuthController.class.getName() + ".next";
    static final Pattern REQUEST_DESTINATION = Pattern.compile("/request/[1-9][0-9]*");
    private static final String ACCOUNT_CONFLICT = "GOOGLE_ACCOUNT_CONFLICT";

    private final MemberRepository members;
    private final AuthService authService;
    private final RefreshCookie refreshCookie;
    private final Validator validator;
    private final JsonMapper jsonMapper;
    private final URI frontendOrigin;

    GoogleAuthController(MemberRepository members, AuthService authService, RefreshCookie refreshCookie,
                         Validator validator, JsonMapper jsonMapper,
                         @Value("${FRONTEND_ORIGIN:${app.cors.frontend-origin:}}") URI frontendOrigin) {
        this.members = members;
        this.authService = authService;
        this.refreshCookie = refreshCookie;
        this.validator = validator;
        this.jsonMapper = jsonMapper;
        if (frontendOrigin == null || frontendOrigin.getHost() == null
                || (!"https".equals(frontendOrigin.getScheme()) && !"http".equals(frontendOrigin.getScheme()))
                || frontendOrigin.getRawUserInfo() != null || !frontendOrigin.getRawPath().isEmpty()
                || frontendOrigin.getRawQuery() != null || frontendOrigin.getRawFragment() != null) {
            throw new IllegalStateException("Google OAuth requires FRONTEND_ORIGIN to be a single HTTP or HTTPS origin");
        }
        this.frontendOrigin = frontendOrigin;
    }

    void callback(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        OidcUser user = (OidcUser) authentication.getPrincipal();
        String subject = user.getSubject();
        if (subject == null || subject.isBlank() || subject.length() > 255) {
            redirectToFrontend(request, response, "failed");
            return;
        }

        Member member = members.findByGoogleSubject(subject).orElse(null);
        if (member != null) {
            if (member.getDeletedAt() != null) {
                redirectToFrontend(request, response, "account-conflict");
                return;
            }
            response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.issue(authService.issueLogin(member)));
            redirectToFrontend(request, response, "signed-in");
            return;
        }

        GoogleEmail email = new GoogleEmail(user.getEmail());
        if (!Boolean.TRUE.equals(user.getEmailVerified()) || !validator.validate(email).isEmpty()) {
            redirectToFrontend(request, response, "email-required");
            return;
        }
        String normalizedEmail = email.value().toLowerCase(Locale.ROOT);
        if (members.existsByEmail(normalizedEmail)) {
            redirectToFrontend(request, response, "account-conflict");
            return;
        }

        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setMaxInactiveInterval((int) SIGNUP_LIFETIME.toSeconds());
        session.setAttribute(SIGNUP_ATTRIBUTE,
                new PendingSignup(subject, normalizedEmail, Instant.now().plus(SIGNUP_LIFETIME)));
        redirectToFrontend(request, response, null);
    }

    @GetMapping(SIGNUP)
    ResponseEntity<Map<String, String>> signup(HttpServletRequest request, CsrfToken csrf) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return completionError(HttpStatus.UNAUTHORIZED, "GOOGLE_SIGNUP_EXPIRED");
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            if (activeSignup(session) == null) {
                return completionError(HttpStatus.UNAUTHORIZED, "GOOGLE_SIGNUP_EXPIRED");
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("csrfToken", csrf.getToken()));
        }
    }

    @PostMapping(path = COMPLETE, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> complete(@Valid @RequestBody NicknameRequest body, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return completionError(HttpStatus.UNAUTHORIZED, "GOOGLE_SIGNUP_EXPIRED");
        }
        Member member;
        synchronized (WebUtils.getSessionMutex(session)) {
            PendingSignup pending = activeSignup(session);
            if (pending == null) {
                return completionError(HttpStatus.UNAUTHORIZED, "GOOGLE_SIGNUP_EXPIRED");
            }

            try {
                member = members.saveAndFlush(Member.fromGoogle(pending.email(), pending.subject(), body.nickname()));
            } catch (DataIntegrityViolationException exception) {
                if (!AuthExceptionHandler.isUniqueConstraintViolation(exception)) {
                    throw exception;
                }
                session.removeAttribute(SIGNUP_ATTRIBUTE);
                return completionError(HttpStatus.CONFLICT, ACCOUNT_CONFLICT);
            }
            session.removeAttribute(SIGNUP_ATTRIBUTE);
        }
        AuthService.LoginResult result = authService.issueLogin(member);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.issue(result))
                .body(AuthResult.from(result.response(), result.simpleMember()));
    }

    void authenticationFailed(HttpServletRequest request, HttpServletResponse response, boolean cancelled) {
        redirectToFrontend(request, response, cancelled ? "cancelled" : "failed");
    }

    void csrfDenied(HttpServletResponse response) throws IOException {
        write(response, HttpStatus.FORBIDDEN, Map.of("code", "GOOGLE_CSRF_INVALID"));
    }

    private static PendingSignup activeSignup(HttpSession session) {
        PendingSignup pending = (PendingSignup) session.getAttribute(SIGNUP_ATTRIBUTE);
        if (pending != null && !pending.expiresAt().isAfter(Instant.now())) {
            session.removeAttribute(SIGNUP_ATTRIBUTE);
            return null;
        }
        return pending;
    }

    private void redirectToFrontend(HttpServletRequest request, HttpServletResponse response, String outcome) {
        HttpSession session = request.getSession(false);
        var location = UriComponentsBuilder.fromUri(frontendOrigin).path(outcome == null ? "/login/google" : "/login");
        if (outcome != null) {
            location.queryParam("google", outcome);
        }
        if (session != null) {
            String next = (String) session.getAttribute(NEXT_ATTRIBUTE);
            if (next != null) {
                location.queryParam("next", next);
            }
            if (outcome == null) {
                session.removeAttribute(NEXT_ATTRIBUTE);
            } else {
                session.invalidate();
            }
        }
        response.setStatus(HttpStatus.SEE_OTHER.value());
        response.setHeader(HttpHeaders.LOCATION, location.build().encode().toUriString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
    }

    private void write(HttpServletResponse response, HttpStatus status, Map<String, String> body) throws IOException {
        response.setStatus(status.value());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }

    private static ResponseEntity<Map<String, String>> completionError(HttpStatus status, String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", code));
    }

    record NicknameRequest(@NotBlank @Size(max = Member.MAX_NICKNAME_LENGTH) String nickname) {}

    private record GoogleEmail(@NotBlank @Email @Size(max = 254) String value) {}

    record PendingSignup(String subject, String email, Instant expiresAt) {}
}
