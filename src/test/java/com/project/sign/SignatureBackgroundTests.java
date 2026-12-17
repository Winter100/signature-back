package com.project.sign;

import com.jayway.jsonpath.JsonPath;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.sign.repository.SignatureBackgroundRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "JWT_ACCESS_SECRET_BASE64=" + SignApplicationTests.TEST_JWT_KEY,
        "JWT_REFRESH_SECRET_BASE64=" + SignApplicationTests.TEST_REFRESH_KEY,
        "STORAGE_R2_BUCKET=false",
        "STORAGE_R2_SIGNATURE_BUCKET=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class SignatureBackgroundTests {
    private static final String API = "/api/v1/me/signature-backgrounds";
    private static final String DESIGN = """
            {"title":"내 배경","design":{"version":1,
            "fill":{"type":"LINEAR","color1":"#ffffff","color2":"#e8ddfa","angle":135,"centerX":50,"centerY":50},
            "decorations":[{"shape":"HEART","color":"#aabbcc","x":75,"y":20,"size":20,"rotation":45,"opacity":60}]}}
            """;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String postgres = System.getenv("SIGN_BACKGROUND_TEST_POSTGRES_URL");
        if (postgres == null) {
            properties.add("spring.datasource.url", () -> "jdbc:h2:mem:signature-backgrounds;MODE=PostgreSQL");
            properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
            properties.add("spring.datasource.username", () -> "sa");
            properties.add("spring.datasource.password", () -> "");
            properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
            properties.add("spring.flyway.enabled", () -> "false");
            return;
        }
        if (!postgres.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::[0-9]+)?/signature_background_test")) {
            throw new IllegalArgumentException("Use a dedicated local signature_background_test database.");
        }
        properties.add("spring.datasource.url", () -> postgres);
        properties.add("spring.datasource.username", () -> System.getenv("SIGN_BACKGROUND_TEST_POSTGRES_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("SIGN_BACKGROUND_TEST_POSTGRES_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired SignatureBackgroundRepository backgrounds;
    private final List<Long> testMemberIds = new ArrayList<>();

    @AfterEach
    void removeTestMembers() {
        for (Long id : testMemberIds) {
            backgrounds.deleteAll(backgrounds.findAllByOwnerIdOrderByUpdatedAtDescIdDesc(id));
            members.deleteById(id);
        }
    }

    @Test
    void creatorCanPersistEditDuplicateAndDeleteOnlyTheirOwnBackgrounds() throws Exception {
        Member creator = member(true);
        Member otherCreator = member(true);
        var creatorAuth = auth(creator, "CREATOR");
        var otherAuth = auth(otherCreator, "CREATOR");

        String result = mvc.perform(post(API).with(creatorAuth).contentType(MediaType.APPLICATION_JSON).content(DESIGN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("내 배경"))
                .andExpect(jsonPath("$.design.decorations[0].shape").value("HEART"))
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(result, "$.id");

        mvc.perform(get(API).with(creatorAuth)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].design.fill.color2").value("#e8ddfa"));
        mvc.perform(get(API).with(otherAuth)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put(API + "/" + id).with(otherAuth).contentType(MediaType.APPLICATION_JSON).content(DESIGN))
                .andExpect(status().isNotFound());
        mvc.perform(delete(API + "/" + id).with(otherAuth)).andExpect(status().isNotFound());

        String updated = DESIGN.replace("내 배경", "수정한 배경").replace("\"x\":75", "\"x\":12");
        mvc.perform(put(API + "/" + id).with(creatorAuth).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isOk()).andExpect(jsonPath("$.design.decorations[0].x").value(12));
        mvc.perform(post(API).with(creatorAuth).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isCreated());
        mvc.perform(get(API).with(creatorAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].title").value("수정한 배경"));
        mvc.perform(delete(API + "/" + id).with(creatorAuth)).andExpect(status().isNoContent());
        mvc.perform(get(API).with(creatorAuth)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void rejectsNonCreatorsAndInvalidDesigns() throws Exception {
        Member fan = member(false);
        Member creator = member(true);
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(get(API).with(auth(fan, "USER"))).andExpect(status().isForbidden());
        mvc.perform(get(API).with(auth(fan, "CREATOR"))).andExpect(status().isForbidden());
        for (String invalid : new String[]{
                DESIGN.replace("내 배경", "   "),
                DESIGN.replace("#e8ddfa", "url(example)"),
                DESIGN.replace("\"x\":75", "\"x\":101"),
                DESIGN.replace("\"size\":20", "\"size\":151"),
                DESIGN.replace("\"rotation\":45", "\"rotation\":360"),
                DESIGN.replace("\"opacity\":60", "\"opacity\":101"),
                DESIGN.replace("HEART", "UNSUPPORTED"),
                DESIGN.replace("\"version\":1", "\"version\":2")
        }) {
            mvc.perform(post(API).with(auth(creator, "CREATOR")).contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(API).with(auth(creator, "CREATOR"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    private Member member(boolean creator) {
        Member member = new Member(UUID.randomUUID() + "@example.test", "password", "배경 테스트");
        if (creator) member.approveCreator(member.getNickname());
        Member saved = members.saveAndFlush(member);
        testMemberIds.add(saved.getId());
        return saved;
    }

    private RequestPostProcessor auth(Member member, String role) {
        return jwt().jwt(token -> token.subject(member.getId().toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
