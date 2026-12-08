package com.project.sign.auth;

import com.project.sign.auth.dto.LoginResponse;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.SimpleMemberResponse;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.security.JwtTokenService;
import com.project.sign.security.MemberPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager memberAuthentication;
    private final JwtTokenService jwtTokenService;
    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberImageUrls imageUrls;

    public Long register(String email, String password, String nickname) {
        Member member = new Member(email, passwordEncoder.encode(password), nickname);
        return memberRepository.save(member).getId();
    }

    public LoginResult login(String email, String password) {
        var credentials = UsernamePasswordAuthenticationToken.unauthenticated(
                email.toLowerCase(Locale.ROOT), password);
        MemberPrincipal member = (MemberPrincipal) memberAuthentication.authenticate(credentials).getPrincipal();

        Jwt access = jwtTokenService.issueAccess(member.memberId(), member.role());
        Jwt refresh = jwtTokenService.issueRefresh(member.memberId());
        LoginResponse response = new LoginResponse(access.getTokenValue(), "Bearer", lifetime(access),
                refresh.getTokenValue(), lifetime(refresh));
        return new LoginResult(response, refresh.getTokenValue(), member.simpleMember());
    }

    public AccessTokenResult refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank() || refreshToken.length() > 4096) {
            throw new BadCredentialsException("Invalid refresh token");
        }

        long memberId;
        try {
            memberId = jwtTokenService.readRefreshMemberId(refreshToken);
        } catch (JwtException e) {
            throw new BadCredentialsException("Invalid refresh token", e);
        }

        Member member = memberRepository.findByIdAndDeletedAtIsNull(memberId)
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));
        Jwt access = jwtTokenService.issueAccess(member.getId(), member.getRole().name());
        SimpleMemberResponse simpleMember = new SimpleMemberResponse(
                member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()),
                member.getRole(), member.getCreatedAt(), member.getAllowSign(), member.isCreatorVerified());
        return new AccessTokenResult(access.getTokenValue(), "Bearer", lifetime(access), simpleMember);
    }

    private static long lifetime(Jwt token) {
        return Duration.between(token.getIssuedAt(), token.getExpiresAt()).toSeconds();
    }

    public record AccessTokenResult(String accessToken, String tokenType, long expiresIn,
                                    SimpleMemberResponse simpleMember) {
    }

    record LoginResult(LoginResponse response, String refreshToken, SimpleMemberResponse simpleMember) {
    }
}
