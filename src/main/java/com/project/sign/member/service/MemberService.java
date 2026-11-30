package com.project.sign.member.service;

import com.project.sign.member.dtos.AllowSignCreatorResponse;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.security.errors.ForbiddenException;
import com.project.sign.security.errors.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class MemberService {

    private final MemberRepository memberRepository;

    /**
     * 사인 요청을 허락한 모든 크리에이터 조회
     */
    @Transactional(readOnly = true)
    public List<AllowSignCreatorResponse> findAllByAllowSignCreator() {
        return memberRepository.findAllByAllowAndRole(true, Role.CREATOR);
    }

    /**
     * 크리에이터가 사인 요청 받을지 말지 변경
     */
    @Transactional
    public void changeAllowSign(Long memberId, Boolean allow) {
        Member member = findByIdOrElseThrow(memberId);

        if (!member.hasRole(Role.CREATOR)) {
            throw new ForbiddenException("크리에이터가 아닙니다.");
        }

        member.changeAllowSign(allow);
    }

    private Member findByIdOrElseThrow(Long memberId) {
        return memberRepository.findById(memberId).orElseThrow(
                () -> new NotFoundException("유저를 찾을 수 없습니다.")
        );
    }
}
