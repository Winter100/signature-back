package com.project.sign;

import com.jayway.jsonpath.JsonPath;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.entities.Member;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.entities.Status;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "FRONTEND_ORIGIN=https://frontend.example",
        "STORAGE_R2_PUBLIC_BASE_URL=https://images.example.com/",
        "storage.r2.bucket=false",
        "spring.datasource.url=jdbc:h2:mem:jwt-security;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(JwtSecurityTests.ProtectedEndpoints.class)
@Transactional
class JwtSecurityTests {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final String PROTECTED = "/api/v1/test/member";
    private static final String ADMIN = "/api/v1/admin/test";
    private static final String PASSWORD = "test-password";

    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired @Qualifier("refreshTokenEncoder") JwtEncoder refreshTokenEncoder;
    @Autowired @Qualifier("refreshTokenDecoder") JwtDecoder refreshTokenDecoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    private Member member;

    @Test
    void developmentExposesSwaggerAndDocumentsApiAuthentication() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());

        String applications = "$.paths['/api/v1/admin/creator-applications";
        String document = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath(applications + "'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath(applications + "/unread-count'].get.responses['200']").exists())
                .andExpect(jsonPath(applications + "/{id}'].get.responses['200']").exists())
                .andExpect(jsonPath(applications + "/{id}/viewed'].put.responses['200']").exists())
                .andExpect(jsonPath(applications + "/{id}/decision'].put.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/auth/refresh'].post.description", containsString("HttpOnly")))
                .andExpect(jsonPath("$.paths['/api/v1/auth/refresh'].post.security").doesNotExist())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        var openApi = JsonPath.parse(document);
        String requestRef = openApi.read(applications
                + "/{id}/decision'].put.requestBody.content['application/json'].schema['$ref']");
        String responseRef = openApi.read(applications
                + "/{id}'].get.responses['200'].content['*/*'].schema['$ref']");
        String summaryRef = openApi.read(applications
                + "'].get.responses['200'].content['*/*'].schema.items['$ref']");
        String requestSchema = requestRef.substring(requestRef.lastIndexOf('/') + 1);
        String responseSchema = responseRef.substring(responseRef.lastIndexOf('/') + 1);
        String summarySchema = summaryRef.substring(summaryRef.lastIndexOf('/') + 1);
        assertThat(openApi.<List<String>>read("$.components.schemas['" + requestSchema
                + "'].properties.status.enum")).containsExactly("ACCEPTED", "REJECTED");
        assertThat(openApi.<Integer>read("$.components.schemas['" + requestSchema
                + "'].properties.reason.maxLength")).isEqualTo(500);
        assertThat(openApi.<String>read("$.components.schemas['" + responseSchema
                + "'].properties.decisionReason.type")).isEqualTo("string");
        assertThat(openApi.<String>read("$.components.schemas['" + summarySchema
                + "'].properties.currentNickname.type")).isEqualTo("string");
    }

    @BeforeEach
    void setUp() {
        member = members.saveAndFlush(new Member("member@example.com", passwordEncoder.encode(PASSWORD), "member"));
    }

    @Test
    void rootHealthEndpointRequiresAuthentication() throws Exception {
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get("/")).andExpect(status().isUnauthorized());
        access("/", token).andExpect(status().isNoContent());
    }

    @Test
    void activitySummaryCountsOutgoingRequestsAndOwnedSignaturesIndependently() throws Exception {
        String summary = "/api/v1/member/summary";
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get(summary)).andExpect(status().isUnauthorized());
        access(summary, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(0))
                .andExpect(jsonPath("$.savedSignCount").value(0))
                .andExpect(jsonPath("$.receivedSignRequestCount").value(0))
                .andExpect(jsonPath("$.recentActivities").isEmpty());

        Member other = members.save(new Member("summary@example.com", passwordEncoder.encode(PASSWORD), "summary"));
        LocalDate date = LocalDate.of(2026, 1, 1);
        SignRequest outgoing = new SignRequest(member, other, "outgoing", null, null, date);
        entityManager.persist(outgoing);
        SignRequest resolved = new SignRequest(member, other, "resolved", null, null, date.plusDays(1));
        resolved.changeStatus(Status.RESOLVE);
        entityManager.persist(resolved);
        entityManager.persist(new SignRequest(other, member, "incoming", null, null, date));
        SignRequest accepted = new SignRequest(other, member, "accepted", null, null, date.plusDays(1));
        accepted.changeStatus(Status.RESOLVE);
        entityManager.persist(accepted);
        SignRequest rejected = new SignRequest(other, member, "rejected", null, null, date.plusDays(2));
        rejected.changeStatus(Status.REJECT);
        entityManager.persist(rejected);
        access(summary, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(1))
                .andExpect(jsonPath("$.savedSignCount").value(0));

        Signature saved = new Signature("member", null, other, member, null, List.of());
        saved.remove();
        entityManager.persist(saved);
        entityManager.persist(new Signature("other", null, member, other, null, List.of()));
        access(summary, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(1))
                .andExpect(jsonPath("$.savedSignCount").value(0))
                .andExpect(jsonPath("$.receivedSignRequestCount").value(1))
                .andExpect(jsonPath("$.recentActivities.length()").value(2))
                .andExpect(jsonPath("$.recentActivities[0].type").value("REQUEST_SENT"));

        outgoing.changeStatus(Status.REJECT);
        access(summary, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(1));

        entityManager.flush();
        jdbc.update("update members set role = 'CREATOR' where id = ?", other.getId());
        entityManager.clear();
        String creatorToken = JsonPath.read(login("summary@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(summary, creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.signRequestCount").value(2))
                .andExpect(jsonPath("$.savedSignCount").value(1))
                .andExpect(jsonPath("$.receivedSignRequestCount").value(0));
    }

    @Test
    void recentActivityMergesLatestRecordsAndRetainsSentGiftAfterRecipientDeletion() throws Exception {
        String summary = "/api/v1/member/summary";
        Member fan = members.saveAndFlush(new Member("activity-fan@example.com", passwordEncoder.encode(PASSWORD), "fan"));
        jdbc.update("update members set role = 'CREATOR' where id = ?", member.getId());
        entityManager.clear();
        Member creator = members.findById(member.getId()).orElseThrow();
        LocalDate day = LocalDate.of(2026, 1, 1);
        Long latestRequestId = null;

        for (int index = 0; index < 6; index++) {
            SignRequest request = new SignRequest(fan, creator, "fan", null, null, day.plusDays(index));
            entityManager.persist(request);
            latestRequestId = request.getId();
        }
        Signature sent = new Signature("fan", null, creator, fan, null, List.of());
        sent.remove();
        entityManager.persist(sent);
        Signature received = new Signature("member", null, fan, creator, null, List.of());
        entityManager.persist(received);
        entityManager.flush();
        jdbc.update("update sign_request set created_at = ? where creator_id = ?",
                Timestamp.from(day.atStartOfDay(ZoneOffset.UTC).toInstant()), creator.getId());
        jdbc.update("update signature set created_at = ? where id in (?, ?)",
                Timestamp.from(day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()), sent.getId(), received.getId());
        jdbc.update("insert into member_activity (member_id, type, occurred_at) values (?, ?, ?)",
                creator.getId(), "PROFILE_UPDATED", Timestamp.from(day.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant()));
        jdbc.update("update members set deleted_at = current_timestamp where id = ?", fan.getId());
        entityManager.clear();

        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(summary, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities.length()").value(5))
                .andExpect(jsonPath("$.recentActivities[0].type").value("PROFILE_UPDATED"))
                .andExpect(jsonPath("$.recentActivities[1].type").value("SIGNATURE_RECEIVED"))
                .andExpect(jsonPath("$.recentActivities[1].counterpartName").value("fan"))
                .andExpect(jsonPath("$.recentActivities[2].type").value("GIFT_SENT"))
                .andExpect(jsonPath("$.recentActivities[2].id").value(sent.getId()))
                .andExpect(jsonPath("$.recentActivities[2].counterpartName").isEmpty())
                .andExpect(jsonPath("$.recentActivities[3].type").value("REQUEST_RECEIVED"))
                .andExpect(jsonPath("$.recentActivities[3].id").value(latestRequestId))
                .andExpect(jsonPath("$.recentActivities[3].counterpartName").isEmpty());
    }

    @Test
    void memberEndpointsReturnNotFoundForDeletedMemberWithValidToken() throws Exception {
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        jdbc.update("update members set deleted_at = current_timestamp where id = ?", member.getId());
        entityManager.clear();

        access("/api/v1/member/simple", token).andExpect(status().isNotFound());
        access("/api/v1/member/summary", token).andExpect(status().isNotFound());
        access("/api/v1/member/profile", token).andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/member/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"updated\",\"profileImageKey\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void memberReceivesAnAccessTokenAndCanUseItWithoutASession() throws Exception {
        String token = JsonPath.read(login("MEMBER@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(cookie().doesNotExist("JSESSIONID"))
                .andExpect(jsonPath("$.tokenType").doesNotExist())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.simpleMember.id").value(member.getId()))
                .andExpect(jsonPath("$.simpleMember.nickname").value(member.getNickname()))
                .andExpect(jsonPath("$.simpleMember.profileImage").hasJsonPath())
                .andExpect(jsonPath("$.simpleMember.role").value(member.getRole().name()))
                .andExpect(jsonPath("$.simpleMember.createdAt").isString())
                .andExpect(jsonPath("$.simpleMember.allowSign").value(false))
                .andExpect(jsonPath("$.simpleMember.creatorVerified").value(false))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        access(PROTECTED, token).andExpect(status().isOk()).andExpect(content().string(member.getId().toString()));
        access(ADMIN, token).andExpect(status().isForbidden());
    }

    @Test
    void blocksSelfSignRequestsBeforeCreatingAnyRequest() throws Exception {
        Member other = members.saveAndFlush(new Member("other-creator@example.com",
                passwordEncoder.encode(PASSWORD), "other"));
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id in (?, ?)",
                member.getId(), other.getId());
        entityManager.clear();
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String path = "/api/v1/sign/request/";
        String body = "{\"nickname\":\"member\"}";

        mvc.perform(post(path + member.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("자신에게는 사인을 요청할 수 없습니다."));
        assertThat(jdbc.queryForObject("select count(*) from sign_request where fan_id = ?", Long.class, member.getId()))
                .isZero();

        mvc.perform(post(path + other.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from sign_request where fan_id = ? and creator_id = ?",
                Long.class, member.getId(), other.getId())).isEqualTo(1L);
    }

    @Test
    void memberWithoutAdminRoleReceivesForbiddenMessage() throws Exception {
        String token = signedToken("sign", "sign-api", "USER", member.getId().toString(),
                Instant.now().plusSeconds(60));

        access(ADMIN, token)
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"insufficient_scope\"")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("이 요청을 수행할 권한이 없습니다."));
    }

    @Test
    void adminCanAccessAdminEndpointsWithAnIssuedToken() throws Exception {
        jdbc.update("update members set role = 'ADMIN' where id = ?", member.getId());
        entityManager.clear();

        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        access(ADMIN, token).andExpect(status().isOk());
    }

    @Test
    void invalidCredentialsAndDeletedMembersReceiveTheSameResponse() throws Exception {
        String failure = login("member@example.com", "wrong")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();
        login("missing@example.com", PASSWORD).andExpect(status().isUnauthorized()).andExpect(content().json(failure));

        jdbc.update("update members set deleted_at = current_timestamp where id = ?", member.getId());
        login("member@example.com", PASSWORD).andExpect(status().isUnauthorized()).andExpect(content().json(failure));
    }

    @Test
    void invalidLoginInputIsRejected() throws Exception {
        login("invalid-email", PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("email"));
        login("", PASSWORD).andExpect(status().isBadRequest());
        login("member@example.com", "").andExpect(status().isBadRequest());
        login("member@example.com", "가".repeat(25)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").doesNotExist());
        mvc.perform(post(LOGIN).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void readsOnlyTheAuthenticatedMembersAccountDetails() throws Exception {
        String path = "/api/v1/member/profile";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());

        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(path + "?memberId=0", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("member@example.com"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andExpect(jsonPath("$.updatedAt").isString())
                .andExpect(jsonPath("$.profileImage").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void profileUpdateRejectsBlankAndAllowsDuplicateNicknames() throws Exception {
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        members.saveAndFlush(new Member("taken@example.com", passwordEncoder.encode(PASSWORD), "taken"));
        String path = "/api/v1/member/profile";

        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"taken\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("taken"));
        assertThat(jdbc.queryForObject("select count(*) from members where nickname = ?", Long.class, "taken"))
                .isEqualTo(2L);
    }

    @Test
    void updatesOnlyTheAuthenticatedMembersProfileAndReturnsItOnRefresh() throws Exception {
        String path = "/api/v1/member/profile";
        String update = """
                {"nickname":"updated-member"}
                """;
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isUnauthorized());

        var response = login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse();
        String access = JsonPath.read(response.getContentAsString(), "$.accessToken");
        jdbc.update("update members set creator_verified = true where email = ?", "member@example.com");
        entityManager.clear();
        mvc.perform(get("/api/v1/member/simple")).andExpect(status().isUnauthorized());
        access("/api/v1/member/simple", access).andExpect(status().isOk())
                .andExpect(jsonPath("$.creatorVerified").value(true));
        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("updated-member"))
                .andExpect(jsonPath("$.creatorVerified").value(true))
                .andExpect(jsonPath("$.profileImage").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.role").value("USER"));

        entityManager.clear();
        refresh(response.getCookie("refreshToken").getValue())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.nickname").value("updated-member"))
                .andExpect(jsonPath("$.simpleMember.creatorVerified").value(true))
                .andExpect(jsonPath("$.simpleMember.profileImage").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void userCanSubmitAndCheckCreatorApplication() throws Exception {
        String application = "/api/v1/member/creator";
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get(application)).andExpect(status().isUnauthorized());
        access(application, token).andExpect(status().isOk()).andExpect(content().json("{\"application\":null}"));

        mvc.perform(post(application).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"creator","homepage":"https://creator.example"}
                                """))
                .andExpect(status().isNoContent());

        String createdAt = JsonPath.read(access(application, token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString(), "$.application.createdAt");
        java.time.Instant.parse(createdAt);

        mvc.perform(post(application).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"duplicate","homepage":"https://duplicate.example"}
                                """))
                .andExpect(status().isConflict());

        access(application, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.createdAt").value(createdAt));
    }

    @Test
    void creatorCanStopNewSignRequestsWithoutRemovingExistingRequests() throws Exception {
        String reception = "/api/v1/member/creator/sign";
        String platforms = "/api/v1/member/creator/platforms";
        String directory = "/api/v1/member/allow/creators";
        Member creator = members.saveAndFlush(
                new Member("creator@example.com", passwordEncoder.encode(PASSWORD), "creator"));
        Member admin = members.saveAndFlush(
                new Member("reception-admin@example.com", passwordEncoder.encode(PASSWORD), "reception-admin"));
        jdbc.update("update members set role = 'CREATOR' where id = ?", creator.getId());
        jdbc.update("update members set role = 'ADMIN' where id = ?", admin.getId());
        entityManager.clear();

        var loginResponse = login("creator@example.com", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.allowSign").value(false))
                .andReturn().getResponse();
        String creatorToken = JsonPath.read(loginResponse.getContentAsString(), "$.accessToken");
        String fanToken = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String adminToken = JsonPath.read(login("reception-admin@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String request = "/api/v1/sign/request/" + creator.getId();

        mvc.perform(get(platforms)).andExpect(status().isOk());
        access(platforms, fanToken).andExpect(status().isOk());
        access(platforms, creatorToken).andExpect(status().isOk());

        String platformSelection = "{\"lists\":[]}";
        mvc.perform(put(platforms).contentType(MediaType.APPLICATION_JSON).content(platformSelection))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(platforms).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON).content(platformSelection))
                .andExpect(status().isForbidden());
        mvc.perform(put(platforms).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(platformSelection))
                .andExpect(status().isForbidden());
        mvc.perform(put(platforms).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(platformSelection))
                .andExpect(status().isNoContent());

        mvc.perform(post(reception).contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/member/creator-settings/sign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":null}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"apply\":true}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(directory)).andExpect(jsonPath("$[0].id").value(creator.getId()));
        mvc.perform(post(request).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"accepted\"}"))
                .andExpect(status().isCreated());

        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"apply\":false}"))
                .andExpect(status().isNoContent());
        entityManager.flush();
        entityManager.clear();
        mvc.perform(put("/api/v1/member/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"creator\",\"allowSign\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowSign").value(false));
        refresh(loginResponse.getCookie("refreshToken").getValue()).andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.allowSign").value(false));
        mvc.perform(get(directory)).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(post(request).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"blocked\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("사인 요청을 받지 않는 크리에이터입니다."));
        access("/api/v1/sign/request/fan", fanToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nickname").value("accepted"));
        jdbc.update("update members set role = 'USER' where id = ?", creator.getId());
        entityManager.clear();
        mvc.perform(post(reception).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void legacySignatureImageRemainsAvailableToItsOwner() throws Exception {
        Member creator = members.saveAndFlush(new Member("legacy-gift@example.com", passwordEncoder.encode(PASSWORD), "legacy"));
        String image = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jAioAAAAASUVORK5CYII=";
        entityManager.persist(new Signature("Alex", "Thank you!", creator, member, image, List.of()));
        entityManager.flush();

        String fanToken = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access("/api/v1/sign/gift", fanToken).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].image").value(image))
                .andExpect(jsonPath("$[0].message").value("Thank you!"));
    }

    @Test
    void readsOnlyOwnRequestForTodayAndKeepsFirstSubmission() throws Exception {
        Member creator = members.saveAndFlush(new Member("today@example.com", passwordEncoder.encode(PASSWORD), "today"));
        Member otherCreator = members.saveAndFlush(
                new Member("other-today@example.com", passwordEncoder.encode(PASSWORD), "other-today"));
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id in (?, ?)",
                creator.getId(), otherCreator.getId());
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        entityManager.persist(new SignRequest(member, creator, "yesterday", null, "old", today.minusDays(1)));
        entityManager.persist(new SignRequest(member, otherCreator, "other", null, "other", today));
        entityManager.flush();
        entityManager.clear();

        String endpoint = "/api/v1/sign/request/" + creator.getId();
        String todayPath = endpoint + "/today";
        String fanToken = JsonPath.read(login("member@example.com", PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        String creatorToken = JsonPath.read(login("today@example.com", PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get(todayPath)).andExpect(status().isUnauthorized());
        access(todayPath, fanToken).andExpect(status().isOk()).andExpect(content().json("{\"request\":null}"));

        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname":"recipient","signInscription":"inscription","messageToCreator":"first message"}
                                """))
                .andExpect(status().isCreated());
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nickname":"duplicate","messageToCreator":"later message"}
                                """))
                .andExpect(status().isCreated());

        jdbc.update("update sign_request set status = 'RESOLVE' where creator_id = ? and request_at = ?",
                creator.getId(), today);
        jdbc.update("update members set allow_sign = false where id = ?", creator.getId());
        entityManager.clear();
        access(todayPath, fanToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.creator.id").value(creator.getId()))
                .andExpect(jsonPath("$.request.nickname").value("recipient"))
                .andExpect(jsonPath("$.request.signInscription").value("inscription"))
                .andExpect(jsonPath("$.request.messageToCreator").value("first message"))
                .andExpect(jsonPath("$.request.createdAt").isNotEmpty());
        access(todayPath, creatorToken).andExpect(status().isOk()).andExpect(content().json("{\"request\":null}"));
    }

    @Test
    void creatorCanReadReplaceAndClearOwnPlatforms() throws Exception {
        String path = "/api/v1/member/creator/platforms";
        Member creator = members.saveAndFlush(
                new Member("platform-creator@example.com", passwordEncoder.encode(PASSWORD), "platform-creator"));
        jdbc.update("update members set role = 'CREATOR' where id = ?", creator.getId());
        jdbc.update("insert into platform (\"value\", sort_order) values (?, 0), (?, 1)", "YouTube", "CHZZK");
        List<Long> platformIds = jdbc.queryForList("select id from platform order by id", Long.class);
        long first = platformIds.get(0);
        long second = platformIds.get(1);
        entityManager.clear();
        String creatorToken = JsonPath.read(login("platform-creator@example.com", PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        String fanToken = JsonPath.read(login("member@example.com", PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").isNotEmpty())
                .andExpect(jsonPath("$[*].value").isNotEmpty());
        mvc.perform(get(path + "/me")).andExpect(status().isUnauthorized());
        access(path + "/me", fanToken).andExpect(status().isForbidden());
        access(path + "/me", creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.lists").isEmpty());

        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lists\":[%d,%d,%d]}".formatted(second, first, second)))
                .andExpect(status().isNoContent());
        access(path + "/me", creatorToken).andExpect(status().isOk())
                .andExpect(content().json("{\"lists\":[%d,%d]}".formatted(first, second)));

        for (String invalid : List.of("{}", "{\"lists\":[null]}", "{\"lists\":[0]}", "{\"lists\":[9223372036854775807]}")) {
            mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        access(path + "/me", creatorToken).andExpect(status().isOk())
                .andExpect(content().json("{\"lists\":[%d,%d]}".formatted(first, second)));

        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lists\":[]}"))
                .andExpect(status().isNoContent());
        access(path + "/me", creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.lists").isEmpty());
    }

    @Test
    void listsCreatorsWithMultiplePlatformsOrNoPlatform() throws Exception {
        Member creator = members.saveAndFlush(
                new Member("card-creator@example.com", passwordEncoder.encode(PASSWORD), "card-creator"));
        Member withoutPlatform = members.saveAndFlush(
                new Member("no-platform@example.com", passwordEncoder.encode(PASSWORD), "no-platform"));
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", creator.getId());
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", withoutPlatform.getId());
        jdbc.update("insert into platform (\"value\", sort_order) values (?, 0), (?, 1)", "CHZZK", "새 플랫폼 Live");
        jdbc.update("""
                insert into member_creator_platforms (member_id, platform_id)
                select ?, id from platform where "value" in (?, ?)
                """, creator.getId(), "CHZZK", "새 플랫폼 Live");
        entityManager.clear();

        String response = mvc.perform(get("/api/v1/member/allow/creators")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].contentTypes").isEmpty())
                .andExpect(jsonPath("$[*].photoCardUrl").isEmpty())
                .andReturn().getResponse().getContentAsString();
        List<List<String>> platforms = JsonPath.read(response, "$[?(@.id == %d)].platforms".formatted(creator.getId()));
        assertThat(platforms).singleElement()
                .satisfies(values -> assertThat(values).containsExactlyInAnyOrder("CHZZK", "새 플랫폼 Live"));
        List<List<String>> noPlatforms = JsonPath.read(response, "$[?(@.id == %d)].platforms".formatted(withoutPlatform.getId()));
        assertThat(noPlatforms).singleElement().satisfies(values -> assertThat(values).isEmpty());
    }

    @Test
    void pagesRequestableCreatorsAfterFilteringByPlatformAndViewer() throws Exception {
        long first = createDirectoryCreator("directory-first");
        long second = createDirectoryCreator("directory-second");
        long third = createDirectoryCreator("directory-third");
        long closed = createDirectoryCreator("directory-closed");
        long deleted = createDirectoryCreator("directory-deleted");
        jdbc.update("update members set allow_sign = false where id = ?", closed);
        jdbc.update("update members set deleted_at = current_timestamp where id = ?", deleted);
        jdbc.update("insert into platform (\"value\", sort_order) values (?, 0)", "Directory Test");
        Long platformId = jdbc.queryForObject("select id from platform where \"value\" = ?", Long.class, "Directory Test");
        for (long id : new long[]{first, third, closed, deleted}) {
            jdbc.update("insert into member_creator_platforms (member_id, platform_id) values (?, ?)", id, platformId);
        }
        jdbc.update("update members set nickname = ? where id = ?", "서랍속 DoYun", third);
        entityManager.clear();

        String base = "/api/v1/member/allow/creators";
        String filtered = base + "/page?size=1&platformId=" + platformId;
        mvc.perform(get(base + "/page")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].id").value(first))
                .andExpect(jsonPath("$.items[1].id").value(second))
                .andExpect(jsonPath("$.items[2].id").value(third))
                .andExpect(jsonPath("$.size").value(12));
        mvc.perform(get(filtered)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(first))
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(filtered + "&page=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(third));
        mvc.perform(get(filtered + "&page=2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(filtered).param("nickname", "랍 속 do yun")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(third))
                .andExpect(jsonPath("$.totalCount").value(1));
        for (String nickname : List.of("Directory Test", "directory closed", "directory deleted", "%", "_")) {
            mvc.perform(get(filtered).param("nickname", nickname)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items").isEmpty())
                    .andExpect(jsonPath("$.totalCount").value(0));
        }
        mvc.perform(get(filtered + "&page=" + Integer.MAX_VALUE).param("nickname", "doyun"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalCount").value(1));
        mvc.perform(get(base + "/page?page=" + Integer.MAX_VALUE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalCount").value(3));
        String token = signedToken("sign", "sign-api", "CREATOR", Long.toString(first), Instant.now().plusSeconds(60));
        access(filtered, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(third))
                .andExpect(jsonPath("$.totalCount").value(1));

        mvc.perform(get(base + "/" + third)).andExpect(status().isOk())
                .andExpect(jsonPath("$.platformDetails[0].id").value(platformId));
        for (long id : new long[]{closed, deleted, member.getId()}) {
            mvc.perform(get(base + "/" + id)).andExpect(status().isNotFound());
        }
        for (String query : List.of("page=-1", "size=0", "size=101", "platformId=0")) {
            mvc.perform(get(base + "/page?" + query)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void pagesOneHundredCreatorsInIdOrderAndSearchesBeyondTheFirstPage() throws Exception {
        long[] ids = new long[101];
        for (int index = 0; index < ids.length; index++) {
            ids[index] = createDirectoryCreator("directory-page-" + index);
        }
        jdbc.update("update members set nickname = ? where id = ?", "Next Page Creator", ids[100]);
        entityManager.clear();

        String url = "/api/v1/member/allow/creators/page?size=100";
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.items.length()").value(100))
                .andExpect(jsonPath("$.items[0].id").value(ids[0]))
                .andExpect(jsonPath("$.items[99].id").value(ids[99]))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(url + "&page=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(ids[100]));
        mvc.perform(get(url).param("nickname", "next page")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(ids[100]))
                .andExpect(jsonPath("$.totalCount").value(1));

        jdbc.update("update members set allow_sign = false where id = ?", ids[100]);
        entityManager.clear();
        mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    private long createDirectoryCreator(String nickname) {
        long id = members.saveAndFlush(new Member(nickname + "@example.com", "unused", nickname)).getId();
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", id);
        return id;
    }

    @Test
    void receivedSignRequestsRequireAuthenticationButCreatorDirectoryIsPublic() throws Exception {
        mvc.perform(get("/api/v1/sign/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PENDING"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mvc.perform(get("/api/v1/member/allow/creators"))
                .andExpect(status().isOk());
    }

    @Test
    void returnsPublicR2ProfileUrlsAcrossMemberAndSignRequestResponses() throws Exception {
        UUID imageKey = UUID.randomUUID();
        String publicUrl = "https://images.example.com/members/profile/" + imageKey;
        Member creator = members.saveAndFlush(new Member("images-creator@example.com", passwordEncoder.encode(PASSWORD), "images-creator"));
        jdbc.update("update members set role = 'CREATOR', allow_sign = true, profile_image_key = ? where id = ?",
                imageKey, creator.getId());
        entityManager.persist(new SignRequest(member, creator, "fan", null, null, LocalDate.of(2026, 1, 1)));
        entityManager.flush();
        entityManager.clear();

        var creatorLogin = login("images-creator@example.com", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.profileImage").value(publicUrl))
                .andReturn().getResponse();
        String creatorToken = JsonPath.read(creatorLogin.getContentAsString(), "$.accessToken");
        String fanToken = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        refresh(creatorLogin.getCookie("refreshToken").getValue()).andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.profileImage").value(publicUrl));
        access("/api/v1/member/simple", creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImage").value(publicUrl));
        access("/api/v1/member/profile", creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImage").value(publicUrl));
        mvc.perform(put("/api/v1/member/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + creatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"images-creator\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImage").value(publicUrl));
        mvc.perform(get("/api/v1/member/allow/creators")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].profileImage").value(publicUrl));
        access("/api/v1/sign/request/fan", fanToken).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].creator.profileImage").value(publicUrl))
                .andExpect(jsonPath("$[0].fan.profileImage").value(org.hamcrest.Matchers.nullValue()));
        access("/api/v1/sign/request?status=PENDING", creatorToken).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].creator.profileImage").value(publicUrl));
    }

    @Test
    void listsReceivedRequestsByStatusForTheAuthenticatedCreator() throws Exception {
        String path = "/api/v1/sign/request";
        Member creator = members.saveAndFlush(new Member("receiver@example.com", passwordEncoder.encode(PASSWORD), "receiver"));
        Member otherCreator = members.saveAndFlush(new Member("other-receiver@example.com", passwordEncoder.encode(PASSWORD), "other"));
        jdbc.update("update members set role = 'CREATOR' where id in (?, ?)", creator.getId(), otherCreator.getId());
        entityManager.clear();

        LocalDate date = LocalDate.of(2026, 1, 1);
        entityManager.persist(new SignRequest(member, creator, "waiting", null, null, date));
        SignRequest resolved = new SignRequest(member, creator, "finished", "cheer", "message", date.plusDays(1));
        resolved.changeStatus(Status.RESOLVE);
        entityManager.persist(resolved);
        entityManager.persist(new SignRequest(member, otherCreator, "private", null, null, date));
        entityManager.flush();

        String creatorToken = JsonPath.read(login("receiver@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        String fanToken = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get(path).param("status", "PENDING")).andExpect(status().isUnauthorized());
        access(path + "?status=PENDING", fanToken).andExpect(status().isForbidden());
        access(path, creatorToken).andExpect(status().isBadRequest());
        access(path + "?status=INVALID", creatorToken).andExpect(status().isBadRequest());
        access(path + "?status=PENDING", creatorToken)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nickname").value("waiting"))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        access(path + "?status=RESOLVE", creatorToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("RESOLVE"))
                .andExpect(jsonPath("$[0].signInscription").value("cheer"))
                .andExpect(jsonPath("$[0].messageToCreator").value("message"));
        access(path + "?status=REJECT", creatorToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void listsOnlyTheAuthenticatedFansRequestsInNewestOrder() throws Exception {
        String path = "/api/v1/sign/request/fan";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        var otherFan = members.saveAndFlush(new Member("other@example.com", passwordEncoder.encode(PASSWORD), "other"));
        var creator = members.saveAndFlush(new Member("creator@example.com", passwordEncoder.encode(PASSWORD), "creator"));
        entityManager.persist(new com.project.sign.sign.entities.SignRequest(member, creator, "first", null, null, LocalDate.of(2026, 1, 1)));
        entityManager.persist(new com.project.sign.sign.entities.SignRequest(otherFan, creator, "private", null, null, LocalDate.of(2026, 1, 1)));
        entityManager.persist(new com.project.sign.sign.entities.SignRequest(member, creator, "latest", "cheer", "message", LocalDate.of(2026, 1, 2)));
        entityManager.flush();
        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(path, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].nickname").value("latest"))
                .andExpect(jsonPath("$[0].creator.nickname").value("creator"))
                .andExpect(jsonPath("$[0].signInscription").value("cheer"))
                .andExpect(jsonPath("$[0].messageToCreator").value("message"))
                .andExpect(jsonPath("$[1].nickname").value("first"));
    }

    @Test
    void pagesAllSentRequestHistoryWithoutRevealingStatusesOrOtherFansRequests() throws Exception {
        String path = "/api/v1/sign/request/fan/history";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        Member otherFan = members.saveAndFlush(new Member("history-other@example.com", passwordEncoder.encode(PASSWORD), "other"));
        Member creator = members.saveAndFlush(new Member("history-creator@example.com", passwordEncoder.encode(PASSWORD), "history creator"));
        LocalDate date = LocalDate.of(2026, 1, 1);
        Instant sameTime = Instant.parse("2026-02-01T00:00:00Z");
        for (int index = 0; index < 21; index++) {
            SignRequest request = new SignRequest(member, creator, "record-" + index, "cheer", "message", date.plusDays(index));
            request.changeStatus(Status.values()[index % Status.values().length]);
            entityManager.persist(request);
            entityManager.flush();
            Instant createdAt = index == 20 ? sameTime.minusSeconds(1) : sameTime;
            jdbc.update("update sign_request set created_at = ? where id = ?", Timestamp.from(createdAt), request.getId());
        }
        entityManager.persist(new SignRequest(otherFan, creator, "private", null, null, date));
        entityManager.flush();
        entityManager.clear();

        String token = JsonPath.read(login("member@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(path, token).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.totalCount").value(21))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].nickname").value("record-19"))
                .andExpect(jsonPath("$.items[0].creatorNickname").value("history creator"))
                .andExpect(jsonPath("$.items[0].signInscription").value("cheer"))
                .andExpect(jsonPath("$.items[0].messageToCreator").value("message"))
                .andExpect(jsonPath("$.items[*].status").doesNotExist())
                .andExpect(jsonPath("$.items[19].nickname").value("record-0"));
        access(path + "?page=1&size=20", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].nickname").value("record-20"));
        access(path + "?page=2&size=20", token).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        access(path + "?page=-1", token).andExpect(status().isBadRequest());
        access(path + "?size=51", token).andExpect(status().isBadRequest());
        access(path + "?size=0", token).andExpect(status().isBadRequest());

        String otherToken = JsonPath.read(login("history-other@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(path, otherToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].nickname").value("private"));
    }

    @Test
    void registeredMemberCanLogInWithAnEncodedPassword() throws Exception {
        register("NEW@example.com", PASSWORD, "new-member")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberId").isNumber())
                .andExpect(jsonPath("$.password").doesNotExist());

        login("new@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simpleMember.nickname").value("new-member"))
                .andExpect(jsonPath("$.simpleMember.role").value("USER"))
                .andExpect(jsonPath("$.simpleMember.creatorVerified").value(false));

        Member registered = members.findByEmailAndDeletedAtIsNull("new@example.com").orElseThrow();
        assertThat(registered.passwordHash()).startsWith("{bcrypt}").isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, registered.passwordHash())).isTrue();
        login("NEW@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void duplicateEmailReturnsConflict() throws Exception {
        register("MEMBER@example.com", PASSWORD, "another-name").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEMBER_ALREADY_EXISTS"));
    }

    @Test
    void nicknameCanBeSharedAtRegistrationAndDuringProfileUpdate() throws Exception {
        register("another@example.com", PASSWORD, "member").andExpect(status().isCreated());
        assertThat(members.findByEmailAndDeletedAtIsNull("another@example.com").orElseThrow().getId())
                .isNotEqualTo(member.getId());

        register("profile@example.com", PASSWORD, "initial-name").andExpect(status().isCreated());
        String token = JsonPath.read(login("profile@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(put("/api/v1/member/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"nickname":"member"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("member"));
    }

    @Test
    void invalidRegistrationReturnsBadRequest() throws Exception {
        register("invalid-email", PASSWORD, "new-member").andExpect(status().isBadRequest());
        register("new@example.com", "가".repeat(25), "new-member").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"));
        register("new@example.com", PASSWORD, "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("nickname"));
    }

    @Test
    void refreshIssuesAnAccessTokenUsingTheCurrentMemberRole() throws Exception {
        var loginResponse = login("member@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshExpiresIn").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(cookie().httpOnly("refreshToken", true))
                .andExpect(cookie().secure("refreshToken", false))
                .andExpect(cookie().path("refreshToken", "/api/v1/auth/refresh"))
                .andExpect(cookie().maxAge("refreshToken", 604800))
                .andExpect(cookie().sameSite("refreshToken", "Lax"))
                .andReturn().getResponse();
        String accessToken = JsonPath.read(loginResponse.getContentAsString(), "$.accessToken");
        String refreshToken = loginResponse.getCookie("refreshToken").getValue();
        Jwt decodedRefresh = refreshTokenDecoder.decode(refreshToken);
        assertThat(Duration.between(decodedRefresh.getIssuedAt(), decodedRefresh.getExpiresAt()))
                .isEqualTo(Duration.ofDays(7));

        access(PROTECTED, refreshToken).andExpect(status().isUnauthorized());
        refresh(accessToken).andExpect(status().isUnauthorized());
        access(ADMIN, accessToken).andExpect(status().isForbidden());

        jdbc.update("update members set role = 'ADMIN' where id = ?", member.getId());
        entityManager.clear();
        String renewedToken = JsonPath.read(refresh(refreshToken)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.simpleMember.id").value(member.getId().intValue()))
                .andExpect(jsonPath("$.simpleMember.nickname").value(member.getNickname()))
                .andExpect(jsonPath("$.simpleMember.role").value("ADMIN"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        access(ADMIN, renewedToken).andExpect(status().isOk());

        jdbc.update("update members set deleted_at = current_timestamp where id = ?", member.getId());
        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutClearsTheRefreshCookieWithoutAnAccessToken() throws Exception {
        String path = "/api/v1/auth/refresh/logout";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie().maxAge("refreshToken", 0))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie().path("refreshToken", "/api/v1/auth/refresh"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie().httpOnly("refreshToken", true));
    }

    @Test
    void refreshRejectsMalformedExpiredAndWrongTypeTokens() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"body-only"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        refresh("").andExpect(status().isUnauthorized());
        refresh("invalid-token").andExpect(status().isUnauthorized());
        refresh(signedRefreshToken("refresh", Instant.now().minusSeconds(60)))
                .andExpect(status().isUnauthorized());
        refresh(signedRefreshToken("access", Instant.now().plusSeconds(60)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRejectsSimpleFormPosts() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .cookie(new Cookie("refreshToken", "unused")))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void invalidTokensAreRejected() throws Exception {
        mvc.perform(get(PROTECTED))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("인증이 필요합니다. 로그인 상태를 확인해 주세요."));

        Instant now = Instant.now();
        Instant future = now.plusSeconds(60);
        String valid = signedToken("sign", "sign-api", "USER", "1", future);
        int signedTokenSuffixStart = valid.lastIndexOf('.') + 1;
        char replacement = valid.charAt(signedTokenSuffixStart) == 'A' ? 'B' : 'A';
        String tampered = valid.substring(0, signedTokenSuffixStart) + replacement + valid.substring(signedTokenSuffixStart + 1);

        access(PROTECTED, tampered)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"invalid_token\"")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("인증이 필요합니다. 로그인 상태를 확인해 주세요."));
        access(PROTECTED, signedToken("sign", "sign-api", "USER", "1", now.minusSeconds(60)))
                .andExpect(status().isUnauthorized());
        access(PROTECTED, signedToken("other", "sign-api", "USER", "1", future))
                .andExpect(status().isUnauthorized());
        access(PROTECTED, signedToken("sign", "other-api", "USER", "1", future))
                .andExpect(status().isUnauthorized());
        access(PROTECTED, signedToken("sign", "sign-api", "OWNER", "1", future))
                .andExpect(status().isUnauthorized());
        access(PROTECTED, signedToken("sign", "sign-api", "USER", "0", future))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void developmentCorsAllowsConfiguredAndLocalOrigins() throws Exception {
        mvc.perform(options("/api/v1/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://frontend.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://frontend.example"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        mvc.perform(options("/api/v1/member/creator")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));

        mvc.perform(options(PROTECTED)
                        .header(HttpHeaders.ORIGIN, "https://other.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s"}
                        """.formatted(email, password)));
    }

    private ResultActions access(String path, String token) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions register(String email, String password, String nickname) throws Exception {
        return mvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"%s","nickname":"%s"}
                        """.formatted(email, password, nickname)));
    }

    private ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("refreshToken", token)));
    }

    private String signedToken(String issuer, String audience, String role, String subject, Instant expiry) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .claim("role", role)
                .claim("token_type", "access")
                .subject(subject)
                .issuedAt(expiry.minusSeconds(120))
                .expiresAt(expiry)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private String signedRefreshToken(String tokenType, Instant expiry) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("sign")
                .audience(List.of("sign-auth"))
                .subject(member.getId().toString())
                .claim("token_type", tokenType)
                .issuedAt(expiry.minusSeconds(120))
                .expiresAt(expiry)
                .build();
        return refreshTokenEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    @RestController
    @TestComponent
    static class ProtectedEndpoints {

        @GetMapping(PROTECTED)
        String member(@AuthenticationPrincipal Jwt jwt) {
            return jwt.getSubject();
        }

        @GetMapping(ADMIN)
        String admin() {
            return "admin";
        }
    }
}
