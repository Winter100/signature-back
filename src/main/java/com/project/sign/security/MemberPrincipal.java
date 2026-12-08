package com.project.sign.security;

import com.project.sign.member.dtos.SimpleMemberResponse;
import com.project.sign.member.entities.Member;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.List;

public final class MemberPrincipal extends User {

    private final Long memberId;
    private final String role;
    private final SimpleMemberResponse simpleMember;

    MemberPrincipal(Member member, String profileImage) {
        super(member.getEmail(), member.passwordHash(),
                List.of(new SimpleGrantedAuthority("ROLE_" + member.getRole().name())));
        this.memberId = member.getId();
        this.role = member.getRole().name();
        this.simpleMember = new SimpleMemberResponse(
                member.getId(), member.getNickname(), profileImage,
                member.getRole(), member.getCreatedAt(), member.getAllowSign(), member.isCreatorVerified());
    }

    public Long memberId() {
        return memberId;
    }

    public String role() {
        return role;
    }

    public SimpleMemberResponse simpleMember() {
        return simpleMember;
    }
}
