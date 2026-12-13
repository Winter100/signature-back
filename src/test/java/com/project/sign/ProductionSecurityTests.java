package com.project.sign;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "spring.datasource.url=jdbc:h2:mem:prod-security-test",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class ProductionSecurityTests {

    @Autowired ApplicationContext context;
    @Autowired MockMvc mvc;

    @Test
    void productionDoesNotRegisterOrExposeTheH2Console() throws Exception {
        assertThat(context.containsBean("h2Console")).isFalse();
        mvc.perform(get("/h2-console/")).andExpect(status().isUnauthorized());
    }

    @Test
    void productionDoesNotServeSwaggerEvenWithAuthentication() throws Exception {
        for (String path : new String[]{"/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs",
                "/v3/api-docs.yaml", "/v3/api-docs/swagger-config"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(jwt())).andExpect(status().isNotFound());
        }
    }

    @Test
    void productionIssuesAnHttpsOnlyRefreshCookie() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"cookie@example.com","password":"test-password","nickname":"cookie"}
                                """))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/auth/login").secure(true).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"cookie@example.com","password":"test-password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly("refreshToken", true))
                .andExpect(cookie().secure("refreshToken", true))
                .andExpect(cookie().sameSite("refreshToken", "None"));
    }
}
