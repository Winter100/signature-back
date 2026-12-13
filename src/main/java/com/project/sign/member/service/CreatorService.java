package com.project.sign.member.service;

import com.project.sign.logging.CommitLog;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberCreatorPlatform;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberCreatorPlatformRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.PlatformRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class CreatorService {
    private final MemberRepository memberRepository;
    private final PlatformRepository platformRepository;
    private final MemberCreatorPlatformRepository memberCreatorPlatformRepository;
    private final MemberImageUrls imageUrls;

    /** 크리에이터의 사인 요청 수신 여부를 저장합니다. */
    @Transactional
    public void changeAllowSign(Long memberId, Boolean allow) {
        lockCreator(memberId).changeAllowSign(allow);
        CommitLog.info(log, "event=creator.sign_setting.saved creatorId={} allowSign={}", memberId, allow);
    }

    /** 크리에이터의 플랫폼 선택을 교체합니다. */
    @Transactional
    public void changePlatform(Long creatorId, List<Long> platformsId) {

        Member creator = lockCreator(creatorId);

        List<Long> platformIds = platformsId.stream().distinct().toList();
        List<Platform> platforms = platformIds.isEmpty() ? List.of() : platformRepository.findSelectedForRead(platformIds);
        if (platforms.size() != platformIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "존재하지 않는 플랫폼이 포함되어 있습니다.");
        }

        memberCreatorPlatformRepository.deleteAllByMemberId(creatorId);
        memberCreatorPlatformRepository.saveAll(platforms.stream()
                .map(platform -> new MemberCreatorPlatform(creator, platform))
                .toList());
        CommitLog.info(log, "event=creator.platforms.saved creatorId={} platformIds={}", creatorId, platformIds);
    }

    /** 플랫폼 전체 목록을 조회합니다. */
    @Transactional(readOnly = true)
    public List<CreatorPlatformResponse> findAllPlatform() {
        return platformRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(platform -> new CreatorPlatformResponse(platform.getId(), platform.getValue(), imageUrls.platform(platform.getImageKey())))
                .toList();
    }

    /** 크리에이터의 선택 플랫폼을 조회합니다. */
    @Transactional(readOnly = true)
    public CreatorPlatformResponse.Selection findMyPlatforms(Long creatorId) {
        requireCreator(memberRepository.findById(creatorId)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.")));
        List<Long> platformIds = memberCreatorPlatformRepository.findByMember_IdIn(List.of(creatorId)).stream()
                .map(link -> link.getPlatform().getId())
                .sorted()
                .toList();
        return new CreatorPlatformResponse.Selection(platformIds);
    }

    /** 크리에이터 회원을 잠그고 권한을 확인합니다. */
    private Member lockCreator(Long memberId) {
        return requireCreator(memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.")));
    }

    /** 회원에게 크리에이터 권한이 있는지 확인합니다. */
    private static Member requireCreator(Member member) {
        if (member.getRole() != Role.CREATOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "크리에이터만 설정을 변경할 수 있습니다.");
        }
        return member;
    }
}
