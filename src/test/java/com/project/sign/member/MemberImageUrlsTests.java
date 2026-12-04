package com.project.sign.member;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class MemberImageUrlsTests {
    private static final UUID KEY = UUID.fromString("f417616f-3dbf-4bc1-8ff8-10454e38a47c");

    @ParameterizedTest
    @ValueSource(strings = {"https://images.example.com", " https://images.example.com/ "})
    void buildsPublicUrlFromStoredObjectKey(String baseUrl) {
        MemberImageUrls urls = new MemberImageUrls(baseUrl);
        assertThat(urls.profile(KEY)).isEqualTo("https://images.example.com/members/profile/" + KEY);
        assertThat(urls.profile(null)).isNull();
    }

    @Test
    void usesSpringImageEndpointWithoutPublicUrl() {
        assertThat(new MemberImageUrls("").profile(KEY)).isEqualTo("/api/v1/member/profile-images/" + KEY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "http://images.example.com", "https://", "https://images.example.com?token=x"})
    void rejectsInvalidBaseUrls(String baseUrl) {
        assertThatIllegalArgumentException().isThrownBy(() -> new MemberImageUrls(baseUrl))
                .withMessageContaining("STORAGE_R2_PUBLIC_BASE_URL");
    }
}
