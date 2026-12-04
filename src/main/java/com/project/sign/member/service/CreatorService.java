package com.project.sign.member.service;

import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberCreatorPlatform;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberCreatorPlatformRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.PlatformRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CreatorService {
    private final MemberRepository members;
    private final PlatformRepository platformRepository;
    private final MemberCreatorPlatformRepository memberCreatorPlatformRepository;

    /**
     * 크리에이터가 사인 요청 받을지 말지 변경
     */
    @Transactional
    public void changeAllowSign(Long memberId, Boolean allow) {
        lockCreator(memberId).changeAllowSign(allow);
    }

    /**
     * 크리에이터 플랫폼 설정
     * 항상 제거하고 다시 만들기
     */
    @Transactional
    public void changePlatform(Long creatorId, List<Long> platformsId) {

        Member creator = lockCreator(creatorId);

        memberCreatorPlatformRepository.deleteAllByMemberId(creatorId);

        List<MemberCreatorPlatform> items = platformsId.stream()
                .distinct()
                .map(value -> new MemberCreatorPlatform(creator, platformRepository.getReferenceById(value)))
                .toList();

        memberCreatorPlatformRepository.saveAll(items);
    }

    @Transactional(readOnly = true)
    public List<Platform> findAllPlatform() {
        return platformRepository.findAll();
    }

    private Member lockCreator(Long memberId) {
        return requireCreator(members.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.")));
    }

    private static Member requireCreator(Member member) {
        if (member.getRole() != Role.CREATOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "크리에이터만 설정을 변경할 수 있습니다.");
        }
        return member;
    }
}
