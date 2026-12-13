package com.project.sign;

import com.jayway.jsonpath.JsonPath;
import com.project.sign.member.entities.Member;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "storage.r2.bucket=false",
        "spring.datasource.url=jdbc:h2:mem:admin-platforms;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class AdminPlatformTests {
    private static final String ADMIN = "/api/v1/admin/platforms";
    private static final String PUBLIC = "/api/v1/member/creator/platforms";
    private static final String DIRECTORY = "/api/v1/member/allow/creators";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;

    @Test
    void managesPlatformOrderAndCascadesDeletionToCreatorSelections() throws Exception {
        RequestPostProcessor admin = auth(100L, "ADMIN");
        Member creator = members.saveAndFlush(new Member("platform-creator@example.test", "password", "platform-creator"));
        jdbc.update("update members set role = 'CREATOR', allow_sign = true where id = ?", creator.getId());
        RequestPostProcessor creatorAuth = auth(creator.getId(), "CREATOR");

        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        mvc.perform(get(ADMIN).with(creatorAuth)).andExpect(status().isForbidden());
        add("Forbidden", creatorAuth).andExpect(status().isForbidden());
        add("   ", admin).andExpect(status().isBadRequest());
        int first = addPlatform("  YouTube  ", admin);
        int second = addPlatform("CHZZK", admin);
        add("YouTube", admin).andExpect(status().isConflict());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value").value("YouTube"))
                .andExpect(jsonPath("$[1].value").value("CHZZK"));

        String selection = "{\"lists\":[%d,%d]}".formatted(first, second);
        mvc.perform(put(PUBLIC).with(creatorAuth).contentType(MediaType.APPLICATION_JSON).content(selection))
                .andExpect(status().isNoContent());
        mvc.perform(put(ADMIN + "/" + first).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"YouTube Live\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first));

        String invalidOrder = "{\"expectedPlatformIds\":[%d,%d],\"platformIds\":[%d,%d]}"
                .formatted(first, second, second, second);
        reorder(invalidOrder, admin).andExpect(status().isBadRequest());
        String order = "{\"expectedPlatformIds\":[%d,%d],\"platformIds\":[%d,%d]}"
                .formatted(first, second, second, first);
        reorder(order, admin).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(second));
        reorder(order, admin).andExpect(status().isConflict());
        mvc.perform(get(PUBLIC)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(second));
        mvc.perform(get(DIRECTORY)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].platforms[0]").value("CHZZK"))
                .andExpect(jsonPath("$[0].platforms[1]").value("YouTube Live"));

        mvc.perform(delete(ADMIN + "/" + second).with(creatorAuth)).andExpect(status().isForbidden());
        mvc.perform(delete(ADMIN + "/" + second).with(admin)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from member_creator_platforms where platform_id = ?",
                Long.class, second)).isZero();
        mvc.perform(get(PUBLIC + "/me").with(creatorAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lists.length()").value(1))
                .andExpect(jsonPath("$.lists[0]").value(first));
        mvc.perform(get(DIRECTORY)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].platforms.length()").value(1))
                .andExpect(jsonPath("$[0].platforms[0]").value("YouTube Live"));
        mvc.perform(put(PUBLIC).with(creatorAuth).contentType(MediaType.APPLICATION_JSON).content(selection))
                .andExpect(status().isBadRequest());
    }

    private RequestPostProcessor auth(Long id, String role) {
        return jwt().jwt(token -> token.subject(id.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private ResultActions add(String value, RequestPostProcessor admin) throws Exception {
        return mvc.perform(post(ADMIN).with(admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"%s\"}".formatted(value)));
    }

    private int addPlatform(String value, RequestPostProcessor admin) throws Exception {
        return JsonPath.read(add(value, admin).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString(), "$.id");
    }

    private ResultActions reorder(String payload, RequestPostProcessor admin) throws Exception {
        return mvc.perform(put(ADMIN + "/order").with(admin).contentType(MediaType.APPLICATION_JSON).content(payload));
    }
}
