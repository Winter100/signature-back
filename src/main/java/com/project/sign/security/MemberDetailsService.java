package com.project.sign.security;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MemberDetailsService implements UserDetailsService {

    private final MemberRepository memberRepository;
    private final MemberImageUrls imageUrls;

    /** 이메일로 활성 회원의 인증 정보를 조회합니다. */
    @Override
    public UserDetails loadUserByUsername(String email) {
        Member member = memberRepository.findByEmailAndDeletedAtIsNull(email)
                .filter(candidate -> candidate.passwordHash() != null)
                .orElseThrow(() -> new UsernameNotFoundException("Member not found"));
        return new MemberPrincipal(member, imageUrls.profile(member.getProfileImageKey()));
    }
}
