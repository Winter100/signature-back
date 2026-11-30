package com.project.sign.security;

import com.project.sign.member.entities.Member;
import com.project.sign.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class MemberDetailsService implements UserDetailsService {

    private final MemberRepository memberRepository;

    @Override
    public UserDetails loadUserByUsername(String email) {
        Optional<Member> member = memberRepository.findByEmailAndDeletedAtIsNull(email);
        if (member.isEmpty()) {
            throw new UsernameNotFoundException("Member not found");
        }
        return new MemberPrincipal(member.get());
    }
}
