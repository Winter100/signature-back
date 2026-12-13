package com.project.sign;

import com.project.sign.member.controller.CreatorController;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberCreatorPlatform;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.MemberCreatorPlatformRepository;
import com.project.sign.member.repository.PlatformRepository;
import com.project.sign.member.repository.CreatorRoleChangeRepository;
import com.project.sign.member.entities.CreatorRoleChange;
import com.project.sign.storage.service.SignatureImageStorage;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.entities.Status;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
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
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class AdminCreatorManagementTests {
    private static final String API = "/api/v1/admin/creators";
    private static final String APPLICATIONS = "/api/v1/admin/creator-applications";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String postgres = System.getenv("SIGN_ADMIN_TEST_POSTGRES_URL");
        if (postgres == null) {
            properties.add("spring.datasource.url", () -> "jdbc:h2:mem:admin-creators;MODE=PostgreSQL");
            properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
            properties.add("spring.datasource.username", () -> "sa");
            properties.add("spring.datasource.password", () -> "");
            return;
        }
        if (!postgres.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::[0-9]+)?/sign_admin_creator_test")) {
            throw new IllegalArgumentException("Use the dedicated local sign_admin_creator_test database.");
        }
        properties.add("spring.datasource.url", () -> postgres);
        properties.add("spring.datasource.username", () -> System.getenv("SIGN_ADMIN_TEST_POSTGRES_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("SIGN_ADMIN_TEST_POSTGRES_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired MemberCreatorPlatformRepository creatorPlatforms;
    @Autowired PlatformRepository platforms;
    @Autowired CreatorApplyRepository applications;
    @Autowired SignRequestRepository requests;
    @Autowired SignatureRepository signatures;
    @MockitoBean SignatureImageStorage signatureImages;
    @MockitoSpyBean CreatorRoleChangeRepository roleChanges;

    @Test
    void enforcesAdminAccessAndReportsDirectoryAndLifetimeStatistics() throws Exception {
        Member admin = member("admin-list", Role.ADMIN);
        Member creator = member("same-creator-name", Role.CREATOR);
        Member otherCreator = member("same-creator-name", Role.CREATOR);
        Member fan = member("fan-list", Role.USER);
        jdbc.update("update members set allow_sign=true where id=?", otherCreator.getId());
        Platform secondPlatform = platforms.saveAndFlush(new Platform("Creator Platform B", 20));
        Platform firstPlatform = platforms.saveAndFlush(new Platform("Creator Platform A", 10));
        creatorPlatforms.saveAndFlush(new MemberCreatorPlatform(creator, secondPlatform));
        creatorPlatforms.saveAndFlush(new MemberCreatorPlatform(creator, firstPlatform));
        Member deleted = member("same-creator-name", Role.CREATOR);
        jdbc.update("update members set deleted_at=current_timestamp where id=?", deleted.getId());
        saveRequest(fan, creator, Status.PENDING, 0);
        saveRequest(fan, creator, Status.RESOLVE, 1);
        saveRequest(fan, creator, Status.REJECT, 2);
        Signature gift = Signature.gift("fan", null, creator, fan, UUID.randomUUID());
        gift.remove();
        signatures.saveAndFlush(gift);
        signatures.saveAndFlush(Signature.gift("self", null, creator, creator, UUID.randomUUID()));

        String detail = API + "/" + creator.getId();
        for (String url : List.of(API, detail, detail + "/approval", detail + "/role-changes")) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).with(auth(fan, Role.USER))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(auth(creator, Role.CREATOR))).andExpect(status().isForbidden());
        }
        change(creator, auth(fan, Role.USER), "USER", "reason").andExpect(status().isForbidden());
        change(creator, auth(creator, Role.CREATOR), "USER", "reason").andExpect(status().isForbidden());

        mvc.perform(get(API).param("nickname", "SAME-CREATOR-NAME").with(auth(admin, Role.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.items[0].acceptingRequests").value(true))
                .andExpect(jsonPath("$.items[0].platforms").isEmpty())
                .andExpect(jsonPath("$.items[1].acceptingRequests").value(false))
                .andExpect(jsonPath("$.items[1].platforms[0].value").value("Creator Platform A"))
                .andExpect(jsonPath("$.items[1].platforms[1].value").value("Creator Platform B"));
        mvc.perform(get(API).param("page", "-1").with(auth(admin, Role.ADMIN))).andExpect(status().isBadRequest());
        mvc.perform(get(detail).with(auth(admin, Role.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.statistics.received").value(3))
                .andExpect(jsonPath("$.profile.platforms[0].value").value("Creator Platform A"))
                .andExpect(jsonPath("$.profile.platforms[1].value").value("Creator Platform B"))
                .andExpect(jsonPath("$.statistics.completed").value(1))
                .andExpect(jsonPath("$.statistics.rejected").value(1))
                .andExpect(jsonPath("$.statistics.pending").value(1))
                .andExpect(jsonPath("$.statistics.gifted").value(1));
        mvc.perform(get(detail + "/approval").with(auth(admin, Role.ADMIN))).andExpect(status().isNoContent());
    }

    @Test
    void paginatesMatchingActiveCreatorsWithStableOrdering() throws Exception {
        Member admin = member("admin-pages", Role.ADMIN);
        for (int index = 0; index < 21; index++) {
            member("paged-creator-" + index, Role.CREATOR);
        }
        member("paged-creator-user", Role.USER);
        RequestPostProcessor credential = auth(admin, Role.ADMIN);
        mvc.perform(get(API).param("nickname", "paged-creator").with(credential))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(21))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].nickname").value("paged-creator-20"));
        mvc.perform(get(API).param("nickname", "paged-creator").param("page", "1").with(credential))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].nickname").value("paged-creator-0"));
    }

    @Test
    void separatesManagedUsersByRoleAndCountsLifetimeFanActivity() throws Exception {
        String usersApi = "/api/v1/admin/users";
        Member admin = member("managed-audience-admin", Role.ADMIN);
        Member creator = member("managed-audience-creator", Role.CREATOR);
        Member fan = member("managed-audience-fan", Role.USER);
        Member deleted = member("managed-audience-deleted", Role.USER);
        jdbc.update("update members set deleted_at=current_timestamp where id=?", deleted.getId());
        saveRequest(fan, creator, Status.PENDING, 0);
        saveRequest(fan, creator, Status.RESOLVE, 1);
        saveRequest(fan, creator, Status.REJECT, 2);
        signatures.saveAndFlush(Signature.gift("stored", null, creator, fan, UUID.randomUUID()));
        Signature removedGift = Signature.gift("removed", null, creator, fan, UUID.randomUUID());
        removedGift.remove();
        signatures.saveAndFlush(removedGift);
        signatures.saveAndFlush(Signature.gift("self", null, fan, fan, UUID.randomUUID()));

        RequestPostProcessor administrator = auth(admin, Role.ADMIN);
        String fanDetail = usersApi + "/" + fan.getId();
        String creatorDetail = usersApi + "/" + creator.getId();
        for (String url : List.of(usersApi, fanDetail, creatorDetail)) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
            mvc.perform(get(url).with(auth(fan, Role.USER))).andExpect(status().isForbidden());
            mvc.perform(get(url).with(auth(creator, Role.CREATOR))).andExpect(status().isForbidden());
        }
        mvc.perform(get(usersApi).param("nickname", "MANAGED-AUDIENCE").with(administrator))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].id").value(fan.getId()))
                .andExpect(jsonPath("$.items[0].role").value("USER"));
        mvc.perform(get(usersApi).param("role", "CREATOR").param("nickname", "managed-audience").with(administrator))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].id").value(creator.getId()));
        mvc.perform(get(usersApi).param("role", "ADMIN").with(administrator)).andExpect(status().isBadRequest());
        mvc.perform(get(usersApi).param("page", "-1").with(administrator)).andExpect(status().isBadRequest());
        mvc.perform(get(usersApi + "/" + admin.getId()).with(administrator)).andExpect(status().isNotFound());
        mvc.perform(get(usersApi + "/" + deleted.getId()).with(administrator)).andExpect(status().isNotFound());
        mvc.perform(get(fanDetail).with(administrator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.creatorStatistics").doesNotExist())
                .andExpect(jsonPath("$.userStatistics.receivedGifts").value(2))
                .andExpect(jsonPath("$.userStatistics.storedGifts").value(1))
                .andExpect(jsonPath("$.userStatistics.sentRequests").value(3))
                .andExpect(jsonPath("$.userStatistics.pending").value(1))
                .andExpect(jsonPath("$.userStatistics.completed").value(1))
                .andExpect(jsonPath("$.userStatistics.rejected").value(1));
        mvc.perform(get(creatorDetail).with(administrator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.creatorStatistics.received").value(3))
                .andExpect(jsonPath("$.creatorStatistics.gifted").value(2))
                .andExpect(jsonPath("$.userStatistics").doesNotExist());
        change(fan, administrator, "USER", "Unchanged role").andExpect(status().isConflict());
    }

    @Test
    void demotesOncePreservesApprovalAndAllowsReapplication() throws Exception {
        Member admin = member("admin-transition", Role.ADMIN);
        Member creator = member("former-creator", Role.USER);
        Member fan = member("fan-transition", Role.USER);
        CreatorApply application = applications.saveAndFlush(new CreatorApply(
                creator, "Approved nickname", "https://example.test", "contact@example.test", "Introduction"));
        String applicationUrl = APPLICATIONS + "/" + application.getId() + "/decision";
        approve(applicationUrl, admin).andExpect(status().isOk());
        String detail = API + "/" + creator.getId();
        mvc.perform(get(detail + "/approval").with(auth(admin, Role.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Approved nickname"))
                .andExpect(jsonPath("$.decisionReason").value("Verified profile"))
                .andExpect(jsonPath("$.approvedAt").isNotEmpty());
        jdbc.update("update creator_apply set decided_at=null where id=?", application.getId());
        mvc.perform(get(detail + "/approval").with(auth(admin, Role.ADMIN)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.approvedAt").doesNotExist());
        jdbc.update("update members set allow_sign=true where id=?", creator.getId());
        SignRequest pending = saveRequest(fan, creator, Status.PENDING, 0);
        SignRequest completed = saveRequest(fan, creator, Status.RESOLVE, 1);
        RequestPostProcessor adminToken = auth(admin, Role.ADMIN);
        change(creator, adminToken, "ADMIN", "reason").andExpect(status().isBadRequest());
        change(creator, adminToken, "USER", " ").andExpect(status().isBadRequest());
        change(fan, adminToken, "USER", "reason").andExpect(status().isConflict());

        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return change(creator, adminToken, "USER", "No longer active").andReturn().getResponse().getStatus();
            });
            var second = executor.submit(() -> {
                start.await();
                return change(creator, auth(admin, Role.ADMIN), "USER", "No longer active").andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 409);
        }

        Member updated = members.findById(creator.getId()).orElseThrow();
        assertThat(updated.getRole()).isEqualTo(Role.USER);
        assertThat(updated.getAllowSign()).isFalse();
        assertThat(updated.isCreatorVerified()).isFalse();
        assertThat(requests.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(Status.REJECT);
        assertThat(requests.findById(completed.getId()).orElseThrow().getStatus()).isEqualTo(Status.RESOLVE);
        mvc.perform(get("/api/v1/admin/users/" + creator.getId()).with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.role").value("USER"))
                .andExpect(jsonPath("$.userStatistics.sentRequests").value(0))
                .andExpect(jsonPath("$.creatorStatistics").doesNotExist());
        mvc.perform(get(detail + "/role-changes").with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].administratorId").value(admin.getId()))
                .andExpect(jsonPath("$[0].reason").value("No longer active"));
        mvc.perform(get(API).param("nickname", "Approved nickname").with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
        mvc.perform(post(CreatorController.ALLOW_SIGN_PATH).with(auth(creator, Role.CREATOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"apply\":true}"))
                .andExpect(status().isForbidden());

        mvc.perform(get(CreatorController.CREATOR_PATH).with(auth(creator, Role.USER)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.application.canReapply").value(true));
        String reapplication = "{\"name\":\"New application\",\"homepage\":\"https://example.test\"}";
        mvc.perform(post(CreatorController.CREATOR_PATH).with(auth(creator, Role.USER))
                .contentType(MediaType.APPLICATION_JSON).content(reapplication)).andExpect(status().isNoContent());
        mvc.perform(post(CreatorController.CREATOR_PATH).with(auth(creator, Role.USER))
                .contentType(MediaType.APPLICATION_JSON).content(reapplication)).andExpect(status().isConflict());
        Long newest = applications.findFirstByMemberIdOrderByCreatedAtDescIdDesc(creator.getId()).orElseThrow().getId();
        approve(APPLICATIONS + "/" + newest + "/decision", admin).andExpect(status().isOk());
        assertThat(members.findById(creator.getId()).orElseThrow().getAllowSign()).isFalse();
        assertThat(applications.findById(application.getId()).orElseThrow().getDecisionReason()).isEqualTo("Verified profile");
        mvc.perform(get(detail + "/approval").with(adminToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("New application"));
    }

    @Test
    void rollsBackMemberAndRequestsIfAuditSaveFails() throws Exception {
        Member admin = member("admin-rollback", Role.ADMIN);
        Member creator = member("creator-rollback", Role.CREATOR);
        Member fan = member("fan-rollback", Role.USER);
        SignRequest pending = saveRequest(fan, creator, Status.PENDING, 0);
        doThrow(new IllegalStateException("audit unavailable")).when(roleChanges).save(any(CreatorRoleChange.class));

        assertThatThrownBy(() -> change(creator, auth(admin, Role.ADMIN), "USER", "Reason"))
                .hasRootCauseMessage("audit unavailable");
        assertThat(members.findById(creator.getId()).orElseThrow().getRole()).isEqualTo(Role.CREATOR);
        assertThat(requests.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(Status.PENDING);
        assertThat(roleChanges.existsByMemberId(creator.getId())).isFalse();
    }

    @Test
    void serializesNewRequestsAndRejectsAGiftStillPreparingWhenDemotionCommits() throws Exception {
        assumeTrue(System.getenv("SIGN_ADMIN_TEST_POSTGRES_URL") != null);
        Member admin = member("admin-race", Role.ADMIN);
        Member creator = member("creator-race", Role.CREATOR);
        Member fan = member("fan-race", Role.USER);
        Member newFan = member("new-fan-race", Role.USER);
        jdbc.update("update members set allow_sign=true where id=?", creator.getId());
        SignRequest pending = saveRequest(fan, creator, Status.PENDING, 0);

        UUID imageKey = UUID.randomUUID();
        var preparing = new CountDownLatch(1);
        var finishPreparing = new CountDownLatch(1);
        doAnswer(invocation -> {
            preparing.countDown();
            assertThat(finishPreparing.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(signatureImages).prepare(creator.getId(), imageKey);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var gift = executor.submit(() -> mvc.perform(post("/api/v1/sign/request/" + pending.getId() + "/gift")
                    .with(auth(creator, Role.CREATOR)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"imageKey\":\"%s\"}".formatted(imageKey))).andReturn().getResponse().getStatus());
            try {
                assertThat(preparing.await(10, TimeUnit.SECONDS)).isTrue();
                var startRequest = new CountDownLatch(1);
                var incoming = executor.submit(() -> {
                    startRequest.await();
                    return mvc.perform(post("/api/v1/sign/request/" + creator.getId())
                            .with(auth(newFan, Role.USER)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                            .andReturn().getResponse().getStatus();
                });
                startRequest.countDown();
                change(creator, auth(admin, Role.ADMIN), "USER", "Reason").andExpect(status().isNoContent());
                assertThat(incoming.get(10, TimeUnit.SECONDS)).isIn(201, 403);
            } finally {
                finishPreparing.countDown();
            }
            assertThat(gift.get(10, TimeUnit.SECONDS)).isEqualTo(403);
        }
        assertThat(requests.findAllByCreatorRequestSignList(creator.getId(), Status.PENDING)).isEmpty();
        assertThat(requests.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(Status.REJECT);
        assertThat(signatures.countSentGifts(creator.getId())).isZero();
    }

    private ResultActions approve(String url, Member admin) throws Exception {
        return mvc.perform(put(url).with(auth(admin, Role.ADMIN)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"ACCEPTED\",\"reason\":\"Verified profile\"}"));
    }

    private ResultActions change(Member creator, RequestPostProcessor credential, String role, String reason) throws Exception {
        return mvc.perform(put(API + "/" + creator.getId() + "/role").with(credential)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"%s\",\"reason\":\"%s\"}".formatted(role, reason)));
    }

    private Member member(String nickname, Role role) {
        Member member = members.saveAndFlush(new Member(UUID.randomUUID() + "@example.test", "password", nickname));
        jdbc.update("update members set role=? where id=?", role.name(), member.getId());
        return member;
    }

    private SignRequest saveRequest(Member fan, Member creator, Status status, long daysAgo) {
        SignRequest request = new SignRequest(fan, creator, null, null, null, LocalDate.now().minusDays(daysAgo));
        request.changeStatus(status);
        return requests.saveAndFlush(request);
    }

    private RequestPostProcessor auth(Member member, Role role) {
        return jwt().jwt(token -> token.subject(member.getId().toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }
}
