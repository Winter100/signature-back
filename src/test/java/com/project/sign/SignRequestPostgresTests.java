package com.project.sign;

import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.service.CreatorService;
import com.project.sign.security.errors.ForbiddenException;
import com.project.sign.sign.dtos.SignRequestDto;
import com.project.sign.sign.service.SignService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "SIGN_REQUEST_TEST_POSTGRES_URL", matches = ".+")
@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "storage.r2.bucket=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("prod")
@Transactional
class SignRequestPostgresTests {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("SIGN_REQUEST_TEST_POSTGRES_URL");
        if (!url.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::[0-9]+)?/sign_request_test")) {
            throw new IllegalArgumentException("Use a disposable local sign_request_test database.");
        }
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> System.getenv("SIGN_REQUEST_TEST_POSTGRES_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("SIGN_REQUEST_TEST_POSTGRES_PASSWORD"));
    }

    @Autowired MemberRepository members;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired CreatorService creatorService;
    @Autowired SignService signService;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void concurrentRequestWaitsForCreatorToTurnOffSignRequests() {
        String password = passwordEncoder.encode("test-password");
        Long fanId = members.saveAndFlush(new Member("fan@example.com", password, "fan")).getId();
        Long creatorId = members.saveAndFlush(
                new Member("concurrent-creator@example.com", password, "concurrent-creator"))
                .getId();
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", creatorId);
        TestTransaction.flagForCommit();
        TestTransaction.end();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pendingRequest = new TransactionTemplate(transactions).execute(transaction -> {
                creatorService.changeAllowSign(creatorId, false);
                Integer updatePid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var request = executor.submit(() ->
                        signService.signRequest(new SignRequestDto("blocked", null, null), fanId, creatorId));

                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                boolean waitingForUpdate = false;
                while (!request.isDone() && System.nanoTime() < deadline) {
                    waitingForUpdate = Boolean.TRUE.equals(jdbc.queryForObject("""
                            select exists (
                                select 1 from pg_locks
                                where not granted and ? = any(pg_blocking_pids(pid))
                            )
                            """, Boolean.class, updatePid));
                    if (waitingForUpdate) break;
                }
                assertThat(waitingForUpdate).isTrue();
                return request;
            });

            assertThatThrownBy(() -> pendingRequest.get(5, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(ForbiddenException.class);
            assertThat(jdbc.queryForObject("select count(*) from sign_request where creator_id = ?",
                    Long.class, creatorId)).isZero();
        } finally {
            jdbc.update("delete from sign_request where creator_id = ?", creatorId);
            jdbc.update("delete from members where id in (?, ?)", creatorId, fanId);
        }
    }
}
