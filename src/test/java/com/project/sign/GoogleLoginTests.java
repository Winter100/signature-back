package com.project.sign;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "app.auth.refresh-cookie-secure=false",
        "app.auth.google.enabled=true",
        "app.auth.google.client-id=test-client",
        "app.auth.google.client-secret=test-secret",
        "app.auth.google.redirect-uri=http://localhost:8080/api/v1/auth/google/callback",
        "FRONTEND_ORIGIN=http://localhost:3000",
        "STORAGE_R2_PUBLIC_BASE_URL=https://images.example.com/",
        "storage.r2.bucket=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class GoogleLoginTests {
    private static final String BASE = "/api/v1/auth/google";
    private static final String CALLBACK = BASE + "/callback";
    private static final String FRONTEND = "http://localhost:3000";
    private static final String PASSWORD_EMAIL = "before-v3@example.com";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired StubGoogle google;
    @LocalServerPort int port;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("SIGN_GOOGLE_TEST_POSTGRES_URL");
        if (url == null) {
            properties.add("spring.datasource.url", () -> "jdbc:h2:mem:google-login;MODE=PostgreSQL");
            properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
            properties.add("spring.datasource.username", () -> "sa");
            properties.add("spring.datasource.password", () -> "");
            properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
            return;
        }
        String user = System.getenv("SIGN_GOOGLE_TEST_POSTGRES_USER");
        String password = System.getenv("SIGN_GOOGLE_TEST_POSTGRES_PASSWORD");
        Flyway.configure().dataSource(url, user, password).target("2").load().migrate();
        new JdbcTemplate(new DriverManagerDataSource(url, user, password)).update("""
                insert into members (email, hash_password, nickname, role, creator_verified, created_at, updated_at)
                values (?, 'existing-hash', 'existing', 'USER', false, current_timestamp, current_timestamp)
                on conflict (email) do nothing
                """, PASSWORD_EMAIL);
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        properties.add("spring.datasource.username", () -> user);
        properties.add("spring.datasource.password", () -> password);
        properties.add("spring.flyway.enabled", () -> true);
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Test
    void servletSetsHttpOnlyLaxCookieForGoogleAuthorization() throws Exception {
        try (HttpClient browser = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + BASE + "/authorization/google")).build();
            HttpResponse<Void> response = browser.send(request, HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isEqualTo(302);
            assertThat(response.headers().firstValue("Set-Cookie").orElseThrow())
                    .contains("JSESSIONID=", "HttpOnly", "SameSite=Lax");
        }
    }

    @Test
    void signupIssuesServiceTokensAndReturningSubjectKeepsItsAccount() throws Exception {
        String subject = UUID.randomUUID().toString();
        String email = subject + "@example.com";
        Signup signup = startSignup(subject, email.toUpperCase(Locale.ROOT));
        assertThat(members.findByGoogleSubject(subject)).isEmpty();
        mvc.perform(get("/api/v1/member/simple").session(signup.session()))
                .andExpect(status().isUnauthorized());
        complete(new Signup(signup.session(), "wrong"), "nickname").andExpect(status().isForbidden());
        complete(signup, " ").andExpect(status().isBadRequest());
        MvcResult completed = complete(signup, "nickname").andExpect(status().isCreated())
                .andExpect(jsonPath("$.simpleMember.nickname").value("nickname"))
                .andExpect(jsonPath("$.simpleMember.role").value("USER"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn();
        Member member = members.findByGoogleSubject(subject).orElseThrow();
        assertThat(member.getEmail()).isEqualTo(email);
        assertThat(member.passwordHash()).isNull();
        complete(signup, "duplicate").andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", "any-password"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/member/simple")
                        .header("Authorization", "Bearer " + read(completed, "accessToken")))
                .andExpect(status().isOk());

        MvcResult login = callback(begin("/request/42"), subject, "changed@example.com", true, true)
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(FRONTEND + "/login?google=signed-in&next=/request/42"))
                .andExpect(content().string(""))
                .andExpect(cookie().httpOnly("refreshToken", true))
                .andReturn();
        Cookie refreshCookie = login.getResponse().getCookie("refreshToken");
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).cookie(refreshCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.id").value(member.getId().intValue()));
        assertThat(members.findByGoogleSubject(subject).orElseThrow().getEmail()).isEqualTo(email);
    }

    @Test
    void rejectsStateNonceInvalidTokenAndUnverifiedEmail() throws Exception {
        Authorization authorization = begin();
        mvc.perform(get(CALLBACK).session(authorization.session()).param("code", "unknown").param("state", "bad"))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(FRONTEND + "/login?google=failed"));
        callback(begin(), "wrong-nonce", "nonce@example.com", true, false)
                .andExpect(redirectedUrl(FRONTEND + "/login?google=failed"));
        Authorization invalidToken = begin();
        String code = google.invalidTokenCode(invalidToken.query());
        mvc.perform(get(CALLBACK).session(invalidToken.session()).param("code", code)
                        .param("state", invalidToken.query().get("state")))
                .andExpect(redirectedUrl(FRONTEND + "/login?google=failed"));
        callback(begin(), "unverified", "unverified@example.com", false, true)
                .andExpect(redirectedUrl(FRONTEND + "/login?google=email-required"));
    }

    @Test
    void cancellationKeepsOnlySafeDestinationsAndSignupCorsAllowsCsrfHeader() throws Exception {
        Authorization authorization = begin("https://other.example/request/42");
        mvc.perform(get(CALLBACK).session(authorization.session()).param("error", "access_denied")
                        .param("state", authorization.query().get("state")))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(FRONTEND + "/login?google=cancelled"));

        mvc.perform(options(BASE + "/complete").header("Origin", FRONTEND)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Content-Type, X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andExpect(header().string("Access-Control-Allow-Headers", "Content-Type, X-CSRF-TOKEN"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options(BASE + "/complete").header("Origin", "https://other.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "X-CSRF-TOKEN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void missingSignupAndExistingOrDeletedAccountsCannotCreateASecondMember() throws Exception {
        String existingEmail = UUID.randomUUID() + "@example.com";
        Member existing = members.saveAndFlush(new Member(existingEmail, "existing-hash", "existing"));
        callback(begin(), "new-subject", existingEmail, true, true)
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(FRONTEND + "/login?google=account-conflict"));
        jdbc.update("update members set deleted_at = current_timestamp where id = ?", existing.getId());
        callback(begin(), "new-subject", existingEmail, true, true)
                .andExpect(redirectedUrl(FRONTEND + "/login?google=account-conflict"));

        String deletedSubject = UUID.randomUUID().toString();
        Member deleted = members.saveAndFlush(Member.fromGoogle("deleted-" + existingEmail, deletedSubject, "deleted"));
        jdbc.update("update members set deleted_at = current_timestamp where id = ?", deleted.getId());
        callback(begin(), deletedSubject, "different@example.com", true, true)
                .andExpect(redirectedUrl(FRONTEND + "/login?google=account-conflict"));

        Signup expired = startSignup("expired", "expired@example.com");
        expired.session().getAttributeNames().asIterator().forEachRemaining(name -> {
            if (name.endsWith(".signup")) {
                expired.session().removeAttribute(name);
            }
        });
        mvc.perform(get(BASE + "/signup").session(expired.session()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GOOGLE_SIGNUP_EXPIRED"));
        complete(expired, "late").andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentSignupCommitsOnlyOneMemberOnPostgres() throws Exception {
        assumeTrue(System.getenv("SIGN_GOOGLE_TEST_POSTGRES_URL") != null);
        assertThat(members.findByEmailAndDeletedAtIsNull(PASSWORD_EMAIL).orElseThrow().passwordHash())
                .isEqualTo("existing-hash");
        String subject = UUID.randomUUID().toString();
        Signup first = startSignup(subject, subject + "@example.com");
        Signup second = startSignup(subject, "other-" + subject + "@example.com");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstStatus = executor.submit(() -> complete(first, "first").andReturn().getResponse().getStatus());
            var secondStatus = executor.submit(() -> complete(second, "second").andReturn().getResponse().getStatus());
            assertThat(new Integer[]{firstStatus.get(), secondStatus.get()}).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(members.findByGoogleSubject(subject)).isPresent();
    }

    private Authorization begin() throws Exception {
        return begin("");
    }

    private Authorization begin(String next) throws Exception {
        MvcResult start = mvc.perform(get(BASE + "/authorization/google").param("next", next))
                .andExpect(status().is3xxRedirection()).andReturn();
        URI location = URI.create(start.getResponse().getRedirectedUrl());
        Map<String, String> query = parseForm(location.getRawQuery());
        assertThat(query).containsEntry("scope", "openid email").containsEntry("code_challenge_method", "S256")
                .containsKeys("state", "nonce", "code_challenge");
        return new Authorization((MockHttpSession) start.getRequest().getSession(false), query);
    }

    private ResultActions callback(Authorization authorization, String subject, String email, boolean verified,
                                   boolean validNonce) throws Exception {
        String code = google.issueCode(authorization.query(), subject, email, verified, validNonce);
        return mvc.perform(get(CALLBACK).session(authorization.session()).param("code", code)
                .param("state", authorization.query().get("state")));
    }

    private Signup startSignup(String subject, String email) throws Exception {
        Authorization authorization = begin("/request/17");
        String previousSessionId = authorization.session().getId();
        MvcResult response = callback(authorization, subject, email, true, true)
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(FRONTEND + "/login/google?next=/request/17"))
                .andExpect(content().string(""))
                .andExpect(cookie().doesNotExist("refreshToken"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) response.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(previousSessionId);
        assertThat(session.getMaxInactiveInterval()).isEqualTo(300);
        MvcResult signup = mvc.perform(get(BASE + "/signup").session(session).header("Origin", FRONTEND))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Access-Control-Allow-Origin", FRONTEND))
                .andReturn();
        return new Signup(session, read(signup, "csrfToken"));
    }

    private ResultActions complete(Signup signup, String nickname) throws Exception {
        return mvc.perform(post(BASE + "/complete").session(signup.session()).header("X-CSRF-TOKEN", signup.csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("nickname", nickname))));
    }

    private String read(MvcResult result, String key) throws IOException {
        return json.readTree(result.getResponse().getContentAsByteArray()).get(key).stringValue();
    }

    private static Map<String, String> parseForm(String value) {
        Map<String, String> fields = new HashMap<>();
        for (String field : value.split("&")) {
            String[] pair = field.split("=", 2);
            fields.put(pair[0], URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return fields;
    }

    private record Authorization(MockHttpSession session, Map<String, String> query) {}

    private record Signup(MockHttpSession session, String csrf) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfiguration {
        @Bean
        StubGoogle stubGoogle(JsonMapper json) throws Exception {
            return new StubGoogle(json);
        }

        @Bean
        @Primary
        ClientRegistrationRepository stubRegistration(StubGoogle google) {
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("google")
                    .clientId("test-client").clientSecret("test-secret")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost:8080" + CALLBACK).scope("openid", "email")
                    .issuerUri(google.origin).authorizationUri(google.origin + "/authorize")
                    .tokenUri(google.origin + "/token").jwkSetUri(google.origin + "/keys").build());
        }
    }

    static class StubGoogle implements AutoCloseable {
        private final JsonMapper json;
        private final RSAKey signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        private final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        private final String origin = "http://127.0.0.1:" + server.getAddress().getPort();
        private final Map<String, Code> codes = new ConcurrentHashMap<>();

        StubGoogle(JsonMapper json) throws Exception {
            this.json = json;
            server.createContext("/keys", request -> respond(request, 200,
                    Map.of("keys", new Object[]{signingKey.toPublicJWK().toJSONObject()})));
            server.createContext("/token", this::exchange);
            server.start();
        }

        String issueCode(Map<String, String> query, String subject, String email, boolean verified, boolean validNonce)
                throws Exception {
            Instant now = Instant.now();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                    new JWTClaimsSet.Builder().issuer(origin).audience("test-client").subject(subject)
                            .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                            .claim("nonce", validNonce ? query.get("nonce") : "invalid")
                            .claim("email", email).claim("email_verified", verified).build());
            jwt.sign(new RSASSASigner(signingKey));
            return storeCode(query, jwt.serialize());
        }

        String invalidTokenCode(Map<String, String> query) {
            return storeCode(query, "invalid-id-token");
        }

        private String storeCode(Map<String, String> query, String token) {
            String code = UUID.randomUUID().toString();
            codes.put(code, new Code(query.get("code_challenge"), token));
            return code;
        }

        private void exchange(HttpExchange request) throws IOException {
            var form = parseForm(new String(request.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Code code = codes.remove(form.get("code"));
            String verifier = form.get("code_verifier");
            String challenge = verifier == null ? null : Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(digest(verifier));
            if (code == null || !code.challenge().equals(challenge)) {
                respond(request, 400, Map.of("error", "invalid_grant"));
                return;
            }
            respond(request, 200, Map.of("token_type", "Bearer", "access_token", "google-access",
                    "expires_in", 60, "id_token", code.idToken()));
        }

        private static byte[] digest(String value) {
            try {
                return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            } catch (java.security.NoSuchAlgorithmException exception) {
                throw new AssertionError(exception);
            }
        }

        private void respond(HttpExchange request, int status, Map<String, ?> payload) throws IOException {
            try (request) {
                byte[] body = json.writeValueAsBytes(payload);
                request.getResponseHeaders().set("Content-Type", "application/json");
                request.sendResponseHeaders(status, body.length);
                request.getResponseBody().write(body);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }

        private record Code(String challenge, String idToken) {}
    }
}
