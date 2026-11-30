package com.project.sign.security;

import com.project.sign.member.entities.Member;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.List;

public final class MemberPrincipal extends User {

    private final Long memberId;
    private final String role;

    MemberPrincipal(Member member) {
        super(member.getEmail(), member.passwordHash(),
                List.of(new SimpleGrantedAuthority("ROLE_" + member.getRole().name())));
        this.memberId = member.getId();
        this.role = member.getRole().name();
    }

    public Long memberId() {
        return memberId;
    }

    public String role() {
        return role;
    }
}
