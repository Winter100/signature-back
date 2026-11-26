package com.project.sign.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

@Configuration(proxyBeanMethods = false)
class JwtConfig {

    static final String ISSUER = "sign";
    static final String AUDIENCE = "sign-api";
    static final String REFRESH_AUDIENCE = "sign-auth";
    static final String ROLE_CLAIM = "role";
    static final String TOKEN_TYPE_CLAIM = "token_type";
    static final String ACCESS_TOKEN_TYPE = "access";
    static final String REFRESH_TOKEN_TYPE = "refresh";
    static final MacAlgorithm ALGORITHM = MacAlgorithm.HS256;
    static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);
    static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(7);

    @Bean
    SigningKeys jwtSigningKeys(@Value("${app.jwt.access-secret:}") String accessSecret,
                               @Value("${app.jwt.refresh-secret:}") String refreshSecret) {
        SecretKey access = signingKey(accessSecret, "JWT_ACCESS_SECRET_BASE64");
        SecretKey refresh = signingKey(refreshSecret, "JWT_REFRESH_SECRET_BASE64");
        if (MessageDigest.isEqual(access.getEncoded(), refresh.getEncoded())) {
            throw new IllegalStateException("JWT access and refresh signing keys must be different");
        }
        return new SigningKeys(access, refresh);
    }

    private SecretKey signingKey(String encodedKey, String variableName) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(variableName + " must be valid Base64");
        }
        if (key.length < 32) {
            throw new IllegalStateException(variableName + " must decode to at least 32 bytes");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    @Primary
    JwtEncoder jwtEncoder(SigningKeys keys) {
        return NimbusJwtEncoder.withSecretKey(keys.access()).algorithm(ALGORITHM).build();
    }

    @Bean
    JwtEncoder refreshTokenEncoder(SigningKeys keys) {
        return NimbusJwtEncoder.withSecretKey(keys.refresh()).algorithm(ALGORITHM).build();
    }

    @Bean
    @Primary
    JwtDecoder jwtDecoder(SigningKeys keys) {
        return decoder(keys.access(), AUDIENCE, ACCESS_TOKEN_TYPE);
    }

    @Bean
    JwtDecoder refreshTokenDecoder(SigningKeys keys) {
        return decoder(keys.refresh(), REFRESH_AUDIENCE, REFRESH_TOKEN_TYPE);
    }

    private JwtDecoder decoder(SecretKey key, String audience, String tokenType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(ALGORITHM).build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setAllowEmptyExpiryClaim(false);
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>(List.of(
                timestamps,
                new JwtIssuerValidator(ISSUER),
                new JwtClaimValidator<List<String>>("aud", values -> values != null && values.contains(audience)),
                new JwtClaimValidator<>("sub", JwtConfig::isMemberId),
                new JwtClaimValidator<>(TOKEN_TYPE_CLAIM, tokenType::equals)
        ));
        if (ACCESS_TOKEN_TYPE.equals(tokenType)) {
            validators.add(new JwtClaimValidator<>(ROLE_CLAIM,
                    role -> "USER".equals(role) || "ADMIN".equals(role) || "CREATOR".equals(role)));
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    private static boolean isMemberId(Object subject) {
        if (!(subject instanceof String memberId)) {
            return false;
        }
        try {
            long id = Long.parseLong(memberId);
            return id > 0 && Long.toString(id).equals(memberId);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    record SigningKeys(SecretKey access, SecretKey refresh) {
    }
}
