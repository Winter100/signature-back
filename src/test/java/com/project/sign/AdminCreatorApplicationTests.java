package com.project.sign;

import com.project.sign.member.controller.CreatorController;
import com.project.sign.member.controller.MemberController;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "storage.r2.bucket=false",
        "STORAGE_R2_PUBLIC_BASE_URL=https://images.example.test",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class AdminCreatorApplicationTests {
    private static final String API = "/api/v1/admin/creator-applications";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String postgres = System.getenv("SIGN_APPLICATION_TEST_POSTGRES_URL");
        if (postgres == null) {
            properties.add("spring.datasource.url", () -> "jdbc:h2:mem:admin-applications;MODE=PostgreSQL");
            properties.add("spring.datasource.username", () -> "sa");
            properties.add("spring.datasource.password", () -> "");
            return;
        }
        if (!postgres.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::[0-9]+)?/sign_creator_application_test")) {
            throw new IllegalArgumentException("Use a disposable local sign_creator_application_test database.");
        }
        properties.add("spring.datasource.url", () -> postgres);
        properties.add("spring.datasource.username", () -> System.getenv("SIGN_APPLICATION_TEST_POSTGRES_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("SIGN_APPLICATION_TEST_POSTGRES_PASSWORD"));
    }

    @Test
    void listsAndReviewsApplicationsWithoutExposingTheReasonToApplicants() throws Exception {
        Member applicant = member("reject-candidate");
        long id = application(applicant);
        UUID profileImage = UUID.randomUUID();
        jdbc.update("update members set nickname = ?, profile_image_key = ? where id = ?",
                "current-candidate", profileImage, applicant.getId());
        String profileUrl = "https://images.example.test/members/profile/" + profileImage;
        String detail = API + "/" + id;
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(get(API).param("status", "REJECTED").with(auth(99L, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        for (Role role : List.of(Role.USER, Role.CREATOR)) {
            mvc.perform(get(API).with(auth(applicant.getId(), role))).andExpect(status().isForbidden());
            mvc.perform(get(detail).with(auth(applicant.getId(), role))).andExpect(status().isForbidden());
            decide(id, auth(applicant.getId(), role), "ACCEPTED", "").andExpect(status().isForbidden());
        }
        mvc.perform(get(API).with(auth(99L, Role.ADMIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].name").value("reject-candidate"))
                .andExpect(jsonPath("$[0].currentNickname").value("current-candidate"))
                .andExpect(jsonPath("$[0].currentRole").value("USER"))
                .andExpect(jsonPath("$[0].profileImage").value(profileUrl))
                .andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get(detail).with(auth(99L, Role.ADMIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("reject-candidate"))
                .andExpect(jsonPath("$.currentNickname").value("current-candidate"))
                .andExpect(jsonPath("$.currentRole").value("USER"))
                .andExpect(jsonPath("$.profileImage").value(profileUrl))
                .andExpect(jsonPath("$.homepage").value("https://example.test/"))
                .andExpect(jsonPath("$.email").value("contact@example.test"));

        RequestPostProcessor admin = auth(99L, Role.ADMIN);
        decide(id, admin, "PENDING", "").andExpect(status().isBadRequest());
        decide(id, admin, "REJECTED", "x".repeat(501)).andExpect(status().isBadRequest());
        decide(id, admin, "REJECTED", "  internal note  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.decisionReason").value("internal note"));
        decide(id, admin, "ACCEPTED", "").andExpect(status().isConflict());
        assertThat(members.findById(applicant.getId()).orElseThrow().getRole()).isEqualTo(Role.USER);
        mvc.perform(get(API).param("status", "REJECTED").with(auth(99L, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("REJECTED"));
        mvc.perform(get(CreatorController.CREATOR_PATH).with(auth(applicant.getId(), Role.USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.status").value("REJECTED"))
                .andExpect(jsonPath("$.application.rejectionAcknowledged").value(false))
                .andExpect(jsonPath("$.application.decisionReason").doesNotExist());

        RequestPostProcessor applicantAuth = auth(applicant.getId(), Role.USER);
        submitApplication(applicantAuth).andExpect(status().isConflict());

        String acknowledgement = CreatorController.CREATOR_PATH + "/" + id + "/acknowledgement";
        Member other = member("other-applicant");
        mvc.perform(put(acknowledgement).with(auth(other.getId(), Role.USER))).andExpect(status().isConflict());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put(acknowledgement).with(applicantAuth)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.application.id").value(id))
                    .andExpect(jsonPath("$.application.rejectionAcknowledged").value(true));
        }

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> submitApplication(auth(applicant.getId(), Role.USER))
                    .andReturn().getResponse().getStatus());
            var second = executor.submit(() -> submitApplication(auth(applicant.getId(), Role.USER))
                    .andReturn().getResponse().getStatus());
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
        }

        assertThat(jdbc.queryForObject("select count(*) from creator_apply where member_id = ?",
                Long.class, applicant.getId())).isEqualTo(2L);
        mvc.perform(get(CreatorController.CREATOR_PATH).with(applicantAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.status").value("PENDING"))
                .andExpect(jsonPath("$.application.rejectionAcknowledged").value(false));
        mvc.perform(get(detail).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.decisionReason").value("internal note"));
        mvc.perform(put(acknowledgement).with(applicantAuth)).andExpect(status().isConflict());
        mvc.perform(get(MemberController.MEMBER_SUMMARY).with(applicantAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.recentActivities[*].type",
                        org.hamcrest.Matchers.contains("APPLICATION_SUBMITTED", "APPLICATION_REJECTED")))
                .andExpect(jsonPath("$.recentActivities[1].counterpartName").isEmpty())
                .andExpect(jsonPath("$.recentActivities[1].decisionReason").doesNotHaveJsonPath());
    }

    @Test
    void countsOnlyPendingUnreadAndSharesFirstViewAcrossAdministrators() throws Exception {
        Member applicant = member("unread-candidate");
        var firstAdmin = auth(99L, Role.ADMIN);
        var secondAdmin = auth(98L, Role.ADMIN);
        String countPath = API + "/unread-count";
        long before = jdbc.queryForObject(
                "select count(*) from creator_apply where status = 'PENDING' and first_viewed_at is null", Long.class);
        long id = application(applicant);
        String detailPath = API + "/" + id;
        String viewedPath = detailPath + "/viewed";

        mvc.perform(get(countPath)).andExpect(status().isUnauthorized());
        mvc.perform(put(viewedPath).with(auth(applicant.getId(), Role.USER))).andExpect(status().isForbidden());
        mvc.perform(get(detailPath).with(firstAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstViewedAt").isEmpty());
        mvc.perform(get(countPath).with(firstAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(before + 1));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> mvc.perform(put(viewedPath).with(firstAdmin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING")).andReturn().getResponse().getContentAsString());
            var second = executor.submit(() -> mvc.perform(put(viewedPath).with(secondAdmin)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            String firstViewedAt = com.jayway.jsonpath.JsonPath.read(first.get(10, TimeUnit.SECONDS), "$.firstViewedAt");
            String repeatedView = com.jayway.jsonpath.JsonPath.read(second.get(10, TimeUnit.SECONDS), "$.firstViewedAt");
            assertThat(firstViewedAt).isNotBlank().isEqualTo(repeatedView);
        }
        mvc.perform(get(countPath).with(secondAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(before));
        mvc.perform(get(API).with(secondAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + id + ")].firstViewedAt").isNotEmpty());

        long approved = application(member("unread-approve"));
        decide(approved, firstAdmin, "ACCEPTED", "").andExpect(status().isOk());
        long rejected = application(member("unread-reject"));
        decide(rejected, firstAdmin, "REJECTED", "").andExpect(status().isOk());
        Member canceling = member("unread-cancel");
        long canceled = application(canceling);
        mvc.perform(put(CreatorController.CREATOR_PATH + "/" + canceled + "/cancel")
                        .with(auth(canceling.getId(), Role.USER)))
                .andExpect(status().isOk());
        mvc.perform(put(API + "/" + rejected + "/viewed").with(firstAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstViewedAt").isEmpty());
        mvc.perform(get(countPath).with(firstAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(before));
        jdbc.update("delete from creator_apply where id in (?, ?, ?, ?)", id, approved, rejected, canceled);
    }

    @Test
    void keepsCanceledApplicationsPrivateAndAllowsFreshApplicationsWithOptionalIntroduction() throws Exception {
        Member applicant = member("cancel-candidate");
        Member other = member("cancel-other");
        var ownerAuth = auth(applicant.getId(), Role.USER);
        var admin = auth(99L, Role.ADMIN);
        String resource = CreatorController.CREATOR_PATH;
        String introduction = "소".repeat(500);
        submitApplication(ownerAuth, introduction + "개").andExpect(status().isBadRequest());
        submitApplication(ownerAuth, introduction).andExpect(status().isNoContent());
        long id = jdbc.queryForObject("select id from creator_apply where member_id = ?", Long.class, applicant.getId());
        String cancellation = resource + "/" + id + "/cancel";

        mvc.perform(put(cancellation).with(auth(other.getId(), Role.USER))).andExpect(status().isNotFound());
        mvc.perform(put(cancellation).with(ownerAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.application").isEmpty());
        mvc.perform(get(resource).with(ownerAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.application").isEmpty());
        mvc.perform(get(API + "/" + id).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.introduction").value(introduction))
                .andExpect(jsonPath("$.canceledAt").isNotEmpty());
        mvc.perform(get(API + "/" + id).with(ownerAuth)).andExpect(status().isForbidden());
        decide(id, admin, "ACCEPTED", "").andExpect(status().isConflict());

        submitApplication(ownerAuth, "   ").andExpect(status().isNoContent());
        Long newId = jdbc.queryForObject("select id from creator_apply where member_id = ? and status = 'PENDING'",
                Long.class, applicant.getId());
        assertThat(newId).isNotEqualTo(id);
        mvc.perform(put(cancellation).with(ownerAuth)).andExpect(status().isConflict());
        mvc.perform(get(resource).with(ownerAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.id").value(newId))
                .andExpect(jsonPath("$.application.introduction").doesNotHaveJsonPath());
        mvc.perform(get(API + "/" + newId).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.introduction").isEmpty());
        assertThat(jdbc.queryForObject("select count(*) from creator_apply where member_id = ?", Long.class, applicant.getId()))
                .isEqualTo(2L);
    }

    @Test
    void approvalAndCancellationCannotBothSucceed() throws Exception {
        Member applicant = member("cancel-approve-race");
        long id = application(applicant);
        String cancellation = CreatorController.CREATOR_PATH + "/" + id + "/cancel";
        try (var executor = Executors.newFixedThreadPool(2)) {
            var cancel = executor.submit(() -> mvc.perform(put(cancellation).with(auth(applicant.getId(), Role.USER)))
                    .andReturn().getResponse().getStatus());
            var approval = executor.submit(() -> decide(id, auth(99L, Role.ADMIN), "ACCEPTED", "")
                    .andReturn().getResponse().getStatus());
            int cancellationStatus = cancel.get(10, TimeUnit.SECONDS);
            assertThat(List.of(cancellationStatus, approval.get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            Member updated = members.findById(applicant.getId()).orElseThrow();
            assertThat(updated.getRole()).isEqualTo(cancellationStatus == 200 ? Role.USER : Role.CREATOR);
            assertThat(jdbc.queryForObject("select status from creator_apply where id = ?", String.class, id))
                    .isEqualTo(cancellationStatus == 200 ? "CANCELED" : "ACCEPTED");
        }
    }

    @Test
    void concurrentApprovalsCommitOnlyOnceAndGrantCreatorRoleWithoutAReason() throws Exception {
        Member applicant = member("approve-candidate");
        long id = application(applicant);
        jdbc.update("update creator_apply set name = ? where id = ?", "  Verified creator  ", id);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> decide(id, auth(99L, Role.ADMIN), "ACCEPTED", " ")
                    .andReturn().getResponse().getStatus());
            var second = executor.submit(() -> decide(id, auth(98L, Role.ADMIN), "ACCEPTED", "")
                    .andReturn().getResponse().getStatus());
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }

        Member approved = members.findById(applicant.getId()).orElseThrow();
        assertThat(approved.getRole()).isEqualTo(Role.CREATOR);
        assertThat(approved.getNickname()).isEqualTo("Verified creator");
        assertThat(approved.isCreatorVerified()).isTrue();
        mvc.perform(get(API + "/" + id).with(auth(99L, Role.ADMIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.currentNickname").value("Verified creator"))
                .andExpect(jsonPath("$.decisionReason").isEmpty());

        mvc.perform(put(MemberController.PROFILE_PATH).with(auth(applicant.getId(), Role.USER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"nickname":"Attempted rename"}
                                """))
                .andExpect(status().isForbidden());
        assertThat(members.findById(applicant.getId()).orElseThrow().getNickname()).isEqualTo("Verified creator");
    }

    @Test
    void approvesPendingApplicationForExistingCreatorWithoutRenaming() throws Exception {
        Member applicant = member("existing-creator");
        long id = application(applicant);
        jdbc.update("update members set role = 'CREATOR' where id = ?", applicant.getId());
        jdbc.update("update creator_apply set name = ? where id = ?", "Name from application", id);

        decide(id, auth(99L, Role.ADMIN), "ACCEPTED", "Reviewed")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.currentRole").value("CREATOR"))
                .andExpect(jsonPath("$.currentNickname").value("existing-creator"))
                .andExpect(jsonPath("$.decisionReason").value("Reviewed"));

        Member approved = members.findById(applicant.getId()).orElseThrow();
        assertThat(approved.getNickname()).isEqualTo("existing-creator");
        assertThat(approved.isCreatorVerified()).isTrue();
    }

    @Test
    void approvalAndProfileEditLeaveTheApprovedNicknameInPlace() throws Exception {
        Member applicant = member("racing-candidate");
        long id = application(applicant);
        jdbc.update("update creator_apply set name = ? where id = ?", "Approved name", id);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var approval = executor.submit(() -> decide(id, auth(99L, Role.ADMIN), "ACCEPTED", "")
                    .andExpect(status().isOk()));
            var edit = executor.submit(() -> mvc.perform(put(MemberController.PROFILE_PATH)
                            .with(auth(applicant.getId(), Role.USER))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"nickname":"Profile edit"}
                                    """))
                    .andReturn().getResponse().getStatus());
            approval.get(10, TimeUnit.SECONDS);
            assertThat(edit.get(10, TimeUnit.SECONDS)).isIn(200, 403);
        }

        assertThat(members.findById(applicant.getId()).orElseThrow().getNickname()).isEqualTo("Approved name");
    }

    @Test
    void invalidLegacyApplicationNameDoesNotPromoteApplicant() throws Exception {
        Member applicant = member("invalid-name-candidate");
        long id = application(applicant);
        jdbc.update("update creator_apply set name = ? where id = ?", "   ", id);

        decide(id, auth(99L, Role.ADMIN), "ACCEPTED", "").andExpect(status().isUnprocessableContent());
        mvc.perform(get(API + "/" + id).with(auth(99L, Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        Member unchanged = members.findById(applicant.getId()).orElseThrow();
        assertThat(unchanged.getRole()).isEqualTo(Role.USER);
        assertThat(unchanged.getNickname()).isEqualTo(applicant.getNickname());
        assertThat(unchanged.isCreatorVerified()).isFalse();
    }

    private ResultActions submitApplication(RequestPostProcessor applicant) throws Exception {
        return mvc.perform(post(CreatorController.CREATOR_PATH).with(applicant)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Updated creator","homepage":"https://example.test/new"}
                        """));
    }

    private ResultActions submitApplication(RequestPostProcessor applicant, String introduction) throws Exception {
        return mvc.perform(post(CreatorController.CREATOR_PATH).with(applicant)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Updated creator","homepage":"https://example.test/new","introduction":"%s"}
                        """.formatted(introduction)));
    }

    private Member member(String name) {
        return members.saveAndFlush(new Member(name + "@example.test", "password", name));
    }

    private long application(Member member) {
        jdbc.update("""
                insert into creator_apply (member_id, name, homepage, email, status, created_at)
                values (?, ?, 'https://example.test/', 'contact@example.test', 'PENDING', current_timestamp)
                """, member.getId(), member.getNickname());
        return jdbc.queryForObject("select id from creator_apply where member_id = ?", Long.class, member.getId());
    }

    private ResultActions decide(long id, RequestPostProcessor credential, String decision, String reason) throws Exception {
        return mvc.perform(put(API + "/" + id + "/decision")
                .with(credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","reason":"%s"}
                        """.formatted(decision, reason)));
    }

    private RequestPostProcessor auth(Long id, Role role) {
        return jwt().jwt(token -> token.subject(id.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

}
