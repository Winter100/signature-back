package com.project.sign.member.service;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.*;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.MemberCreatorPlatformRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.storage.service.MemberImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MemberService {

    private final MemberRepository memberRepository;
    private final MemberCreatorPlatformRepository creatorPlatforms;
    private final CreatorApplyRepository creatorApplyRepository;
    private final MemberImageStorage images;
    private final TransactionTemplate transactions;
    private final MemberImageUrls imageUrls;

    /**
     * 간단한 멤버 정보 조회
     */
    @Transactional(readOnly = true)
    public SimpleMemberResponse simpleMember(Long memberId) {
        return simpleResponse(findActive(memberId));
    }

    /**
     * 사인 요청을 허락한 모든 크리에이터 조회
     */
    @Transactional(readOnly = true)
    public List<AllowSignCreatorResponse> findAllByAllowSignCreator() {
        List<Member> creators = memberRepository.findAllByAllowAndRole(true, Role.CREATOR);
        if (creators.isEmpty()) {
            return List.of();
        }
        List<Long> creatorIds = creators.stream().map(Member::getId).toList();
        var platformsByMemberId = creatorPlatforms.findByMember_IdIn(creatorIds).stream()
                .collect(Collectors.groupingBy(platform -> platform.getMember().getId(),
                        Collectors.mapping(link -> link.getPlatform().getValue(), Collectors.toUnmodifiableSet())));

        return creators.stream()
                .map(member -> new AllowSignCreatorResponse(
                        member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), member.getRole(),
                        platformsByMemberId.getOrDefault(member.getId(), Set.of())))
                .toList();
    }

    /**
     * 내 활용 요약 조회
     */
    @Transactional(readOnly = true)
    public PlaySummaryResponse playSummary(Long memberId) {
        return memberRepository.getPlaySummary(memberId)
                .orElseThrow(MemberService::memberNotFound);
    }


    /**
     * 내 프로필 조회
     */
    @Transactional(readOnly = true)
    public MemberProfileResponse profile(Long memberId) {
        Member member = findActive(memberId);
        return new MemberProfileResponse(
                member.getEmail(),
                imageUrls.profile(member.getProfileImageKey()),
                member.getCreatedAt(),
                member.getUpdatedAt()
        );
    }

    /**
     * 크리에이터 신청
     */
    @Transactional
    public void creatorApply(Long memberId, CreatorApplyRequest req) {

        creatorApplyRepository.insertCreatorApply(
                memberId,
                req.name(),
                req.homepage(),
                req.email(),
                ApplyStatus.PENDING.name()
        );
    }

    /**
     * 크리에이터 신청 여부 조회
     */
    @Transactional(readOnly = true)
    public Boolean findCreatorApply(Long memberId) {
        return creatorApplyRepository.existsByMemberId(memberId);
    }

    public SimpleMemberResponse updateProfile(Long memberId, UpdateProfileRequest request) {
        UUID key = request.profileImageKey();
        if (key != null && !memberRepository.existsByIdAndProfileImageKeyAndDeletedAtIsNull(memberId, key)) {
            if (!memberRepository.existsByIdAndDeletedAtIsNull(memberId)) {
                throw memberNotFound();
            }
            images.prepare(memberId, key);
        }
        return transactions.execute(status -> saveProfile(memberId, request));
    }

    private SimpleMemberResponse saveProfile(Long memberId, UpdateProfileRequest request) {
        Member member = memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(MemberService::memberNotFound);
        UUID key = request.profileImageKey();
        UUID previousKey = member.getProfileImageKey();
        if (key != null && !key.equals(previousKey)) {
            images.attach(memberId, key);
            images.scheduleDeletion(previousKey);
        }
        member.updateProfile(request.nickname().strip(), key);

        try {
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            if (exception.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.", exception);
            }
            throw exception;
        }

        return simpleResponse(member);
    }

    private Member findActive(Long memberId) {
        return memberRepository.findByIdAndDeletedAtIsNull(memberId)
                .orElseThrow(MemberService::memberNotFound);
    }

    private static ResponseStatusException memberNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.");
    }

    private SimpleMemberResponse simpleResponse(Member member) {
        return new SimpleMemberResponse(member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()),
                member.getRole(), member.getCreatedAt(), member.getAllowSign(), member.isCreatorVerified());
    }
}
