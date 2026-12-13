package com.project.sign.member.service;

import com.project.sign.logging.CommitLog;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.AdminCreatorApplication;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberActivity;
import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.member.repository.MemberActivityRepository;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.MemberRepository;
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
public class AdminCreatorApplicationService {
    private final CreatorApplyRepository applications;
    private final MemberRepository members;
    private final MemberActivityRepository activities;
    private final MemberImageUrls imageUrls;

    /** 상태별 크리에이터 신청을 조회해 요약으로 변환합니다. */
    @Transactional(readOnly = true)
    public List<AdminCreatorApplication.Summary> list(ApplyStatus status) {
        return applications.findSummariesByStatus(status).stream()
                .map(row -> new AdminCreatorApplication.Summary(
                        row.id(), row.name(), row.currentNickname(), imageUrls.profile(row.profileImageKey()),
                        row.currentRole(), row.status(), row.createdAt(), row.firstViewedAt()))
                .toList();
    }

    /** 크리에이터 신청의 상세 응답을 생성합니다. */
    @Transactional(readOnly = true)
    public AdminCreatorApplication.Detail detail(Long id) {
        return toDetail(applications.findById(id).orElseThrow(this::notFound));
    }

    /** 미열람 신청 수를 집계합니다. */
    @Transactional(readOnly = true)
    public AdminCreatorApplication.UnreadCount unreadCount() {
        return new AdminCreatorApplication.UnreadCount(applications.countByStatusAndFirstViewedAtIsNull(ApplyStatus.PENDING));
    }

    /** 신청 열람 시각을 기록합니다. */
    @Transactional
    public AdminCreatorApplication.Detail markViewed(Long id) {
        CreatorApply application = applications.findByIdForUpdate(id).orElseThrow(this::notFound);
        application.markViewed();
        return toDetail(application);
    }

    /** 신청 심사 결과와 처리 정보를 저장합니다. */
    @Transactional
    public AdminCreatorApplication.Detail decide(Long id, Long administratorId, AdminCreatorApplication.DecisionRequest request) {
        CreatorApply application = applications.findByIdForUpdate(id).orElseThrow(this::notFound);
        if (application.getStatus() != ApplyStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 신청입니다.");
        }

        ApplyStatus status = switch (request.status()) {
            case ACCEPTED -> ApplyStatus.ACCEPTED;
            case REJECTED -> ApplyStatus.REJECTED;
        };
        if (status == ApplyStatus.ACCEPTED) {
            Member applicant = application.getMember();
            if (applicant == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "신청자를 찾을 수 없습니다.");
            }
            approveApplicant(applicant.getId(), application.getName());
        }

        String reason = request.reason() == null ? "" : request.reason().strip();
        application.recordDecision(status, reason.isEmpty() ? null : reason);
        if (status == ApplyStatus.REJECTED && application.getMember() != null
                && application.getMember().getDeletedAt() == null) {
            activities.save(new MemberActivity(application.getMember().getId(), RecentActivity.Type.APPLICATION_REJECTED));
        }
        CommitLog.info(log, "event=creator.application.decided applicationId={} administratorId={} status={}",
                id, administratorId, status);
        return toDetail(application);
    }

    /** 신청자에게 크리에이터 권한을 부여합니다. */
    private void approveApplicant(Long memberId, String applicationName) {
        Member member = members.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "활성 신청자만 승인할 수 있습니다."));
        if (member.getRole() == Role.CREATOR) {
            member.approveCreator(member.getNickname());
            return;
        }
        if (member.getRole() != Role.USER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "일반 회원과 크리에이터의 신청만 승인할 수 있습니다.");
        }

        String nickname = applicationName.strip();
        if (nickname.isBlank() || nickname.length() > Member.MAX_NICKNAME_LENGTH) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "신청 이름을 닉네임으로 사용할 수 없습니다.");
        }
        member.approveCreator(nickname);
    }

    /** 신청서와 현재 회원 정보를 상세 응답으로 변환합니다. */
    private AdminCreatorApplication.Detail toDetail(CreatorApply application) {
        Member member = application.getMember();
        boolean active = member != null && member.getDeletedAt() == null;
        return new AdminCreatorApplication.Detail(
                application.getId(), active ? member.getId() : null, application.getName(), active ? member.getNickname() : null,
                active ? imageUrls.profile(member.getProfileImageKey()) : null,
                active ? member.getRole() : null,
                application.getHomepage(), application.getEmail(), application.getStatus(),
                application.getCreatedAt(), application.getDecisionReason(), application.getIntroduction(),
                application.getCanceledAt(), application.getFirstViewedAt());
    }

    /** 크리에이터 신청을 찾을 수 없다는 예외를 생성합니다. */
    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "크리에이터 신청을 찾을 수 없습니다.");
    }
}
