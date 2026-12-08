package com.project.sign;

import com.project.sign.member.controller.CreatorController;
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
        "spring.datasource.url=jdbc:h2:mem:admin-applications;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class AdminCreatorApplicationTests {
    private static final String API = "/api/v1/admin/creator-applications";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;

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
    }

    @Test
    void concurrentApprovalsCommitOnlyOnceAndGrantCreatorRoleWithoutAReason() throws Exception {
        Member applicant = member("approve-candidate");
        long id = application(applicant);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> decide(id, auth(99L, Role.ADMIN), "ACCEPTED", " ")
                    .andReturn().getResponse().getStatus());
            var second = executor.submit(() -> decide(id, auth(98L, Role.ADMIN), "ACCEPTED", "")
                    .andReturn().getResponse().getStatus());
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }

        assertThat(members.findById(applicant.getId()).orElseThrow().getRole()).isEqualTo(Role.CREATOR);
        mvc.perform(get(API + "/" + id).with(auth(99L, Role.ADMIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.decisionReason").isEmpty());
    }

    private ResultActions submitApplication(RequestPostProcessor applicant) throws Exception {
        return mvc.perform(post(CreatorController.CREATOR_PATH).with(applicant)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"Updated creator","homepage":"https://example.test/new"}
                        """));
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
