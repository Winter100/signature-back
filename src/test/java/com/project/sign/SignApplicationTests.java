package com.project.sign;

import com.project.sign.member.dtos.CreatorApplyRequest;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.service.CreatorApplicationService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:dev-context-test;MODE=PostgreSQL",
		"spring.datasource.driver-class-name=org.h2.Driver",
		"spring.datasource.username=sa",
		"spring.datasource.password=",
		"spring.jpa.hibernate.ddl-auto=create-drop",
		"STORAGE_R2_BUCKET=false"
})
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class SignApplicationTests {

	static final String TEST_JWT_KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
	static final String TEST_REFRESH_KEY = "ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8=";

	@Autowired ApplicationContext context;
	@Autowired MockMvc mvc;
	@Autowired MemberRepository members;
	@Autowired CreatorApplicationService applications;
	@Autowired TransactionTemplate transactions;

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void onlyLogsCommittedApplications(CapturedOutput output) {
		var member = members.save(new Member("logging-member@example.com", "password", "logging-member"));
		var request = new CreatorApplyRequest("Applicant", "https://logging-homepage.example",
				"logging-contact@example.com", "private application introduction");
		String event = "event=creator.application.submitted";

		transactions.executeWithoutResult(status -> {
			applications.creatorApply(member.getId(), request);
			assertThat(output.getOut()).doesNotContain(event);
			status.setRollbackOnly();
		});
		applications.findCreatorApply(member.getId());
		assertThat(output.getOut()).doesNotContain("event=creator.");

		applications.creatorApply(member.getId(), request);

		assertThat(output.getOut().lines().filter(line -> line.contains(event))).singleElement()
				.asString().contains("applicationId=", "memberId=" + member.getId(), "status=PENDING")
				.doesNotContain(request.email(), request.homepage(), request.introduction());
	}

	@Test
	void developmentStartsWithoutR2() throws Exception {
		assertThat(context.containsBean("h2Console")).isTrue();
		assertThat(context.containsBean("storageController")).isFalse();
		mvc.perform(post("/api/v1/storage/uploads").with(jwt()))
				.andExpect(status().isNotFound());
	}

	@Nested
	@TestPropertySource(properties = {
			"spring.datasource.url=jdbc:h2:mem:dev-r2-context-test;MODE=PostgreSQL",
			"STORAGE_R2_BUCKET=sign",
			"STORAGE_R2_ACCESS_KEY_ID=test",
			"STORAGE_R2_SECRET_ACCESS_KEY=test"
	})
	class WithR2 {
		@Autowired MockMvc r2Mvc;
		@Autowired MemberRepository members;

		@Test
		void configuredBucketEnablesUploadApi() throws Exception {
			var member = members.save(new Member("dev-r2@example.com", "password", "dev-r2"));
			r2Mvc.perform(post("/api/v1/storage/uploads")
							.with(jwt().jwt(token -> token.subject(member.getId().toString())))
							.contentType(MediaType.APPLICATION_JSON)
							.content("""
									{"purpose":"PROFILE","contentType":"image/png","contentLength":123}
									"""))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.uploadUrl", containsString("/sign/staging/")));
		}
	}

	@Test
	void developmentAllowsLocalFrontendPreflight() throws Exception {
		mvc.perform(options("/api/v1/auth/refresh")
						.header(HttpHeaders.ORIGIN, "http://localhost:3000")
						.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
						.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type"))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
				.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
	}

}
