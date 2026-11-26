package com.project.sign.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class JwtKeyTests {

    private static final String KEY = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";

    @ParameterizedTest
    @ValueSource(strings = {"", "AA==", "!!!"})
    void startupFailsWithoutAValidSigningKey(String key) {
        new ApplicationContextRunner()
                .withUserConfiguration(JwtConfig.class)
                .withPropertyValues("app.jwt.access-secret=" + key)
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseMessage(key.equals("!!!")
                                ? "JWT_ACCESS_SECRET_BASE64 must be valid Base64"
                                : "JWT_ACCESS_SECRET_BASE64 must decode to at least 32 bytes"));
    }

    @Test
    void startupFailsWithoutARefreshKey() {
        new ApplicationContextRunner()
                .withUserConfiguration(JwtConfig.class)
                .withPropertyValues("app.jwt.access-secret=" + KEY)
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("JWT_REFRESH_SECRET_BASE64 must decode to at least 32 bytes"));
    }

    @Test
    void startupRejectsReusingTheAccessKeyForRefresh() {
        new ApplicationContextRunner()
                .withUserConfiguration(JwtConfig.class)
                .withPropertyValues("app.jwt.access-secret=" + KEY, "app.jwt.refresh-secret=" + KEY)
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("JWT access and refresh signing keys must be different"));
    }
}
