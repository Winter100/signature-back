package com.project.sign.member.service;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.*;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberActivity;
import com.project.sign.member.entities.MemberCreatorPlatform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberCreatorPlatformRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.MemberActivityRepository;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.storage.service.MemberImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MemberService {
    private static final int RECENT_ACTIVITY_LIMIT = 5;

    private final MemberRepository memberRepository;
    private final MemberActivityRepository activities;
    private final SignRequestRepository signRequests;
    private final SignatureRepository signatures;
    private final MemberCreatorPlatformRepository creatorPlatforms;
    private final MemberImageStorage images;
    private final TransactionTemplate transactions;
    private final MemberImageUrls imageUrls;

    /** 회원의 기본 정보를 조회합니다. */
    @Transactional(readOnly = true)
    public SimpleMemberResponse simpleMember(Long memberId) {
        return simpleResponse(findActive(memberId));
    }

    /** 사인 요청을 받는 크리에이터 목록을 조회합니다. */
    @Transactional(readOnly = true)
    public List<AllowSignCreatorResponse> findAllByAllowSignCreator() {
        return toCreatorResponses(memberRepository.findAllByAllowAndRole(true, Role.CREATOR));
    }

    /** 플랫폼, 닉네임과 조회 회원을 기준으로 사인 요청 가능 크리에이터를 조회합니다. */
    @Transactional(readOnly = true)
    public RequestableCreatorPage requestableCreators(int page, int size, Long platformId, Long viewerId, String nickname) {
        PageRequest pagination = PageRequest.of(page, size);
        String searchNickname = nickname.replace(" ", "").strip();
        // JPA accepts an int offset even though the page request can represent larger offsets.
        Page<Member> result = pagination.getOffset() > Integer.MAX_VALUE
                ? new PageImpl<>(List.of(), pagination, memberRepository.countRequestableCreators(
                        Role.CREATOR, viewerId, platformId, searchNickname))
                : memberRepository.findRequestableCreators(Role.CREATOR, viewerId, platformId, searchNickname, pagination);
        return new RequestableCreatorPage(toCreatorResponses(result.getContent()), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /** 지정한 크리에이터가 사인 요청을 받는지 확인해 정보를 반환합니다. */
    @Transactional(readOnly = true)
    public AllowSignCreatorResponse requestableCreator(Long id) {
        Member creator = memberRepository.findByIdAndRoleAndAllowSignTrueAndDeletedAtIsNull(id, Role.CREATOR)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return toCreatorResponses(List.of(creator)).getFirst();
    }

    /** 크리에이터와 플랫폼 정보를 목록 응답으로 변환합니다. */
    private List<AllowSignCreatorResponse> toCreatorResponses(List<Member> creators) {
        List<Long> creatorIds = creators.stream().map(Member::getId).toList();
        var platformsByMemberId = platformsForMembers(creatorIds);
        return creators.stream()
                .map(member -> {
                    List<CreatorPlatformResponse> details = platformsByMemberId.getOrDefault(member.getId(), List.of());
                    return new AllowSignCreatorResponse(
                            member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), member.getRole(),
                            details.stream().map(CreatorPlatformResponse::value).toList(), details);
                })
                .toList();
    }

    /** 회원별로 선택한 플랫폼을 묶어 조회합니다. */
    Map<Long, List<CreatorPlatformResponse>> platformsForMembers(List<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        return creatorPlatforms.findByMember_IdIn(memberIds).stream()
                .sorted(Comparator.comparingInt((MemberCreatorPlatform link) ->
                                link.getPlatform().getSortOrder())
                        .thenComparing(link -> link.getPlatform().getId()))
                .collect(Collectors.groupingBy(link -> link.getMember().getId(),
                        Collectors.mapping(link -> {
                            var platform = link.getPlatform();
                            return new CreatorPlatformResponse(platform.getId(), platform.getValue(), imageUrls.platform(platform.getImageKey()));
                        }, Collectors.toUnmodifiableList())));
    }

    /** 보낸 사인 요청 수와 보관한 사인 수를 집계합니다. */
    @Transactional(readOnly = true)
    public PlaySummaryResponse playSummary(Long memberId) {
        PlaySummaryResponse.Counts counts = memberRepository.getPlaySummary(memberId)
                .orElseThrow(MemberService::memberNotFound);
        PageRequest limit = PageRequest.of(0, RECENT_ACTIVITY_LIMIT);
        List<RecentActivity> recent = new ArrayList<>();
        activities.findTop5ByMemberIdOrderByOccurredAtDescIdDesc(memberId).forEach(row ->
                recent.add(new RecentActivity(row.getType(), row.getId(), null, row.getOccurredAt())));
        signRequests.findRecentOutgoing(memberId, limit)
                .forEach(row -> recent.add(row.activity(RecentActivity.Type.REQUEST_SENT)));
        signatures.findRecentReceived(memberId, limit)
                .forEach(row -> recent.add(row.activity(RecentActivity.Type.SIGNATURE_RECEIVED)));
        if (counts.role() == Role.CREATOR) {
            signRequests.findRecentIncoming(memberId, limit)
                    .forEach(row -> recent.add(row.activity(RecentActivity.Type.REQUEST_RECEIVED)));
            signatures.findSentGifts(memberId, limit).forEach(row -> recent.add(new RecentActivity(
                    RecentActivity.Type.GIFT_SENT, row.id(), row.fanNickname(), row.giftedAt())));
        }
        List<RecentActivity> latest = recent.stream()
                .sorted(Comparator.comparing(RecentActivity::occurredAt).reversed()
                        .thenComparing(RecentActivity::id, Comparator.reverseOrder())
                        .thenComparing(RecentActivity::type))
                .limit(RECENT_ACTIVITY_LIMIT)
                .toList();
        return new PlaySummaryResponse(counts.signRequestCount(), counts.savedSignCount(), counts.receivedSignRequestCount(), latest);
    }


    /** 활성 회원의 프로필을 조회합니다. */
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

    /** 프로필에 연결할 이미지를 준비하고 변경을 저장합니다. */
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

    /** 프로필 정보를 변경하고 이미지 연결을 갱신합니다. */
    private SimpleMemberResponse saveProfile(Long memberId, UpdateProfileRequest request) {
        Member member = memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(MemberService::memberNotFound);
        String nickname = request.nickname() == null ? null : request.nickname().strip();
        if (member.getRole() == Role.CREATOR) {
            if (nickname != null && !nickname.equals(member.getNickname())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "크리에이터는 닉네임을 변경할 수 없습니다.");
            }
            nickname = member.getNickname();
        } else if (nickname == null || nickname.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "닉네임을 입력해 주세요.");
        }
        UUID key = request.profileImageKey();
        UUID previousKey = member.getProfileImageKey();
        boolean imageChanged = key != null && !key.equals(previousKey);
        boolean nicknameChanged = !nickname.equals(member.getNickname());
        if (!imageChanged && !nicknameChanged) return simpleResponse(member);
        if (imageChanged) {
            images.attach(memberId, key);
            images.scheduleDeletion(previousKey);
        }
        member.updateProfile(nickname, key);

        try {
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            if (exception.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.", exception);
            }
            throw exception;
        }

        activities.save(new MemberActivity(memberId, RecentActivity.Type.PROFILE_UPDATED));
        return simpleResponse(member);
    }

    /** 활성 회원을 조회합니다. */
    private Member findActive(Long memberId) {
        return memberRepository.findByIdAndDeletedAtIsNull(memberId)
                .orElseThrow(MemberService::memberNotFound);
    }

    /** 활성 회원을 찾을 수 없다는 예외를 생성합니다. */
    private static ResponseStatusException memberNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다.");
    }

    /** 회원 기본 정보와 이미지 URL을 응답으로 변환합니다. */
    private SimpleMemberResponse simpleResponse(Member member) {
        return new SimpleMemberResponse(member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()),
                member.getRole(), member.getCreatedAt(), member.getAllowSign(), member.isCreatorVerified());
    }
}
