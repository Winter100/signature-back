package com.project.sign.member.service;

import com.project.sign.member.dtos.CreatorApplyRequest;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.CreatorApplyResponse;
import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberActivity;
import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.member.repository.MemberActivityRepository;
import com.project.sign.member.entities.MemberCreatorPlatform;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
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
    private final MemberRepository memberRepository;
    private final PlatformRepository platformRepository;
    private final MemberCreatorPlatformRepository memberCreatorPlatformRepository;
    private final CreatorApplyRepository creatorApplyRepository;
    private final MemberActivityRepository activities;
    private final MemberImageUrls imageUrls;

    /**
     * 크리에이터가 사인 요청 받을지 말지 변경
     */
    @Transactional
    public void changeAllowSign(Long memberId, Boolean allow) {
        lockCreator(memberId).changeAllowSign(allow);
    }

    /**
     * 크리에이터 플랫폼 설정
     */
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
    }

    /**
     * 크리에이터 신청
     */
    @Transactional
    public void creatorApply(Long memberId, CreatorApplyRequest req) {
        Member applicant = lockApplicant(memberId);
        creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId).ifPresent(latest -> {
            if (!canReapply(latest, applicant.getRole())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 새 크리에이터 신청을 할 수 없습니다.");
            }
        });
        String introduction = req.introduction() == null ? "" : req.introduction().strip();
        creatorApplyRepository.save(new CreatorApply(applicant, req.name(), req.homepage(), req.email(),
                introduction.isEmpty() ? null : introduction));
        activities.save(new MemberActivity(memberId, RecentActivity.Type.APPLICATION_SUBMITTED));
    }

    /**
     * 크리에이터 신청 여부 조회
     */
    @Transactional(readOnly = true)
    public CreatorApplyResponse findCreatorApply(Long memberId) {
        Role role = memberRepository.findByIdAndDeletedAtIsNull(memberId).map(Member::getRole).orElse(null);
        return creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .filter(application -> application.getStatus() != ApplyStatus.CANCELED)
                .map(application -> applicationResponse(application, role))
                .orElseGet(() -> new CreatorApplyResponse(null));
    }

    @Transactional
    public CreatorApplyResponse cancelApplication(Long memberId, Long applicationId) {
        CreatorApply application = creatorApplyRepository.findOwnedByIdForUpdate(applicationId, memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "신청을 찾을 수 없습니다."));
        if (application.getStatus() != ApplyStatus.PENDING) throw cancellationConflict();

        lockApplicant(memberId);
        boolean latest = creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .filter(record -> record.getId().equals(applicationId))
                .isPresent();
        if (!latest) throw cancellationConflict();

        application.cancel();
        return new CreatorApplyResponse(null);
    }

    private ResponseStatusException cancellationConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "최신 심사 대기 신청만 취소할 수 있습니다.");
    }

    @Transactional
    public CreatorApplyResponse acknowledgeRejection(Long memberId, Long applicationId) {
        lockApplicant(memberId);
        CreatorApply latest = creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .filter(record -> record.getId().equals(applicationId) && record.getStatus() == ApplyStatus.REJECTED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "확인할 수 있는 최신 거절 신청이 없습니다."));
        latest.acknowledgeRejection();
        return applicationResponse(latest, Role.USER);
    }

    private boolean canReapply(CreatorApply application, Role role) {
        return role == Role.USER && switch (application.getStatus()) {
            case CANCELED, ACCEPTED -> true;
            case REJECTED -> application.getRejectionAcknowledgedAt() != null;
            case PENDING -> false;
        };
    }

    private CreatorApplyResponse applicationResponse(CreatorApply application, Role role) {
        return new CreatorApplyResponse(new CreatorApplyResponse.Application(
                application.getId(), application.getStatus(), application.getCreatedAt(),
                application.getRejectionAcknowledgedAt() != null, canReapply(application, role)));
    }

    private Member lockApplicant(Long memberId) {
        Member member = memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다."));
        if (member.getRole() != Role.USER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "일반 회원만 크리에이터 신청을 처리할 수 있습니다.");
        }
        return member;
    }

    @Transactional(readOnly = true)
    public List<CreatorPlatformResponse> findAllPlatform() {
        return platformRepository.findAllByOrderBySortOrderAscIdAsc().stream()
                .map(platform -> new CreatorPlatformResponse(platform.getId(), platform.getValue(), imageUrls.platform(platform.getImageKey())))
                .toList();
    }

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

    private Member lockCreator(Long memberId) {
        return requireCreator(memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.")));
    }

    private static Member requireCreator(Member member) {
        if (member.getRole() != Role.CREATOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "크리에이터만 설정을 변경할 수 있습니다.");
        }
        return member;
    }
}
