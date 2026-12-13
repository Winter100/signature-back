package com.project.sign.member.service;

import com.project.sign.logging.CommitLog;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.AdminCreator;
import com.project.sign.member.dtos.AdminUser;
import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorRoleChange;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.CreatorRoleChangeRepository;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.sign.entities.Status;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
@RequiredArgsConstructor
public class AdminCreatorService {
    private final MemberRepository members;
    private final MemberService memberService;
    private final CreatorApplyRepository applications;
    private final CreatorRoleChangeRepository roleChanges;
    private final SignRequestRepository requests;
    private final SignatureRepository signatures;
    private final MemberImageUrls imageUrls;

    /** 크리에이터 목록을 닉네임으로 검색해 페이지 단위로 조회합니다. */
    @Transactional(readOnly = true)
    public AdminCreator.Directory list(String nickname, int page) {
        return list(Role.CREATOR, nickname, page);
    }

    /** 지정한 역할의 회원 목록을 닉네임으로 검색합니다. */
    @Transactional(readOnly = true)
    public AdminCreator.Directory list(Role role, String nickname, int page) {
        var result = members.findByRoleAndDeletedAtIsNullAndNicknameContainingIgnoreCase(
                role, nickname.strip(), PageRequest.of(page, 20, Sort.by(Sort.Direction.DESC, "id")));
        Map<Long, List<CreatorPlatformResponse>> platforms = role == Role.CREATOR
                ? memberService.platformsForMembers(result.getContent().stream().map(Member::getId).toList())
                : Map.of();
        return new AdminCreator.Directory(result.map(member -> profile(member,
                        platforms.getOrDefault(member.getId(), List.of()))).getContent(),
                result.getTotalElements(), result.getTotalPages());
    }

    /** 크리에이터 프로필과 사인 활동 통계를 조회합니다. */
    @Transactional(readOnly = true)
    public AdminCreator.Detail detail(Long id) {
        Member member = findManagedMember(id);
        return new AdminCreator.Detail(creatorProfile(member), creatorStatistics(id));
    }

    /** 회원의 프로필과 사인 활동 통계를 조회합니다. */
    @Transactional(readOnly = true)
    public AdminUser.Detail userDetail(Long id) {
        Member member = members.findByIdAndDeletedAtIsNull(id)
                .filter(candidate -> candidate.getRole() == Role.USER || candidate.getRole() == Role.CREATOR)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다."));
        if (member.getRole() == Role.CREATOR) {
            return new AdminUser.Detail(creatorProfile(member), creatorStatistics(id), null);
        }
        var counts = statusCounts(requests.countByFanAndStatus(id));
        var gifts = signatures.countReceivedGifts(id);
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        var statistics = new AdminUser.Statistics(gifts.total(), gifts.total() - gifts.deleted(), total,
                counts.getOrDefault(Status.RESOLVE, 0L), counts.getOrDefault(Status.REJECT, 0L),
                counts.getOrDefault(Status.PENDING, 0L));
        return new AdminUser.Detail(profile(member, List.of()), null, statistics);
    }

    /** 크리에이터 정보와 선택 플랫폼을 프로필로 변환합니다. */
    private AdminCreator.Profile creatorProfile(Member member) {
        var platforms = memberService.platformsForMembers(List.of(member.getId()));
        return profile(member, platforms.getOrDefault(member.getId(), List.of()));
    }

    /** 크리에이터의 사인 요청 상태별 통계를 조회합니다. */
    private AdminCreator.Statistics creatorStatistics(Long id) {
        var counts = statusCounts(requests.countByCreatorAndStatus(id));
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        return new AdminCreator.Statistics(total, counts.getOrDefault(Status.RESOLVE, 0L),
                counts.getOrDefault(Status.REJECT, 0L), counts.getOrDefault(Status.PENDING, 0L),
                signatures.countSentGifts(id));
    }

    /** 조회한 집계 결과를 상태별 건수로 변환합니다. */
    private EnumMap<Status, Long> statusCounts(List<SignRequestRepository.StatusCount> rows) {
        var counts = new EnumMap<Status, Long>(Status.class);
        rows.forEach(row -> counts.put(row.getStatus(), row.getCount()));
        return counts;
    }

    /** 회원의 승인된 크리에이터 신청 정보를 조회합니다. */
    @Transactional(readOnly = true)
    public Optional<AdminCreator.Approval> approval(Long id) {
        findManagedMember(id);
        return applications.findFirstByMemberIdAndStatusOrderByCreatedAtDescIdDesc(id, ApplyStatus.ACCEPTED)
                .map(application -> new AdminCreator.Approval(application.getName(), application.getHomepage(),
                        application.getEmail(), application.getIntroduction(), application.getCreatedAt(),
                        application.getDecisionReason(), application.getDecidedAt()));
    }

    /** 회원의 역할 변경 이력을 조회합니다. */
    @Transactional(readOnly = true)
    public List<AdminCreator.RoleChange> history(Long id) {
        findManagedMember(id);
        return roleChanges.findByMemberIdOrderByChangedAtDescIdDesc(id).stream()
                .map(change -> new AdminCreator.RoleChange(change.getId(), change.getAdministratorId(),
                        change.getAdministratorNickname(), change.getPreviousRole(), change.getNextRole(),
                        change.getReason(), change.getChangedAt()))
                .toList();
    }

    /** 회원 역할을 변경하고 변경 이력을 기록합니다. */
    @Transactional
    public void changeRole(Long id, Long administratorId, AdminCreator.RoleUpdate update) {
        if (update.role() != Role.USER || update.reason().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "일반 유저로 변경할 사유를 입력해 주세요.");
        }
        Member administrator = members.findByIdAndDeletedAtIsNull(administratorId)
                .filter(member -> member.getRole() == Role.ADMIN)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        Member member = members.findActiveByIdForUpdate(id).orElseThrow(this::notFound);
        if (member.getRole() != Role.CREATOR) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 크리에이터만 일반 유저로 변경할 수 있습니다.");
        }

        member.demoteCreator();
        requests.closePendingByCreator(id);
        roleChanges.save(new CreatorRoleChange(id, administrator, update.reason().strip()));
        CommitLog.info(log, "event=creator.role.changed memberId={} administratorId={} previousRole={} newRole={}",
                id, administratorId, Role.CREATOR, Role.USER);
    }

    /** 관리 대상인 활성 회원을 조회합니다. */
    private Member findManagedMember(Long id) {
        return members.findByIdAndDeletedAtIsNull(id)
                .filter(member -> member.getRole() == Role.CREATOR
                        || (member.getRole() == Role.USER && roleChanges.existsByMemberId(id)))
                .orElseThrow(this::notFound);
    }

    /** 회원과 플랫폼 정보를 관리자용 프로필로 변환합니다. */
    private AdminCreator.Profile profile(Member member, List<CreatorPlatformResponse> platforms) {
        return new AdminCreator.Profile(member.getId(), member.getNickname(),
                imageUrls.profile(member.getProfileImageKey()), member.getRole(), Boolean.TRUE.equals(member.getAllowSign()),
                platforms, member.getCreatedAt());
    }

    /** 관리 대상 회원을 찾을 수 없다는 예외를 생성합니다. */
    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "크리에이터를 찾을 수 없습니다.");
    }
}
