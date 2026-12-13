package com.project.sign.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class JwtTokenService {

    private final JwtEncoder accessTokenEncoder;
    private final JwtEncoder refreshTokenEncoder;
    private final JwtDecoder refreshTokenDecoder;

    public JwtTokenService(JwtEncoder accessTokenEncoder,
                           @Qualifier("refreshTokenEncoder") JwtEncoder refreshTokenEncoder,
                           @Qualifier("refreshTokenDecoder") JwtDecoder refreshTokenDecoder) {
        this.accessTokenEncoder = accessTokenEncoder;
        this.refreshTokenEncoder = refreshTokenEncoder;
        this.refreshTokenDecoder = refreshTokenDecoder;
    }

    /** 회원과 역할 정보로 액세스 토큰을 생성합니다. */
    public Jwt issueAccess(Long memberId, String role) {
        JwtClaimsSet claims = claims(memberId, JwtConfig.ACCESS_TOKEN_TYPE, JwtConfig.AUDIENCE,
                JwtConfig.ACCESS_TOKEN_LIFETIME)
                .claim(JwtConfig.ROLE_CLAIM, role)
                .build();
        return encode(accessTokenEncoder, claims);
    }

    /** 회원 정보로 갱신 토큰을 생성합니다. */
    public Jwt issueRefresh(Long memberId) {
        JwtClaimsSet claims = claims(memberId, JwtConfig.REFRESH_TOKEN_TYPE, JwtConfig.REFRESH_AUDIENCE,
                JwtConfig.REFRESH_TOKEN_LIFETIME)
                .id(UUID.randomUUID().toString())
                .build();
        return encode(refreshTokenEncoder, claims);
    }

    /** 갱신 토큰을 검증하고 회원 ID를 읽습니다. */
    public long readRefreshMemberId(String token) {
        return Long.parseLong(refreshTokenDecoder.decode(token).getSubject());
    }

    /** 토큰 종류와 만료 시각을 포함한 JWT 클레임을 구성합니다. */
    private JwtClaimsSet.Builder claims(Long memberId, String tokenType, String audience, Duration lifetime) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .audience(List.of(audience))
                .subject(memberId.toString())
                .claim(JwtConfig.TOKEN_TYPE_CLAIM, tokenType)
                .issuedAt(now)
                .expiresAt(now.plus(lifetime));
    }

    /** 클레임에 서명해 JWT를 생성합니다. */
    private Jwt encode(JwtEncoder encoder, JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(JwtConfig.ALGORITHM).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims));
    }
}
