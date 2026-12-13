package com.project.sign.member.service;

import com.project.sign.logging.CommitLog;
import com.project.sign.member.dtos.CreatorApplyRequest;
import com.project.sign.member.dtos.CreatorApplyResponse;
import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.MemberActivity;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.MemberActivityRepository;
import com.project.sign.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Slf4j
@RequiredArgsConstructor
public class CreatorApplicationService {
    private final MemberRepository memberRepository;
    private final CreatorApplyRepository creatorApplyRepository;
    private final MemberActivityRepository activities;

    /** 회원의 신청 가능 여부를 확인하고 크리에이터 신청을 저장합니다. */
    @Transactional
    public void creatorApply(Long memberId, CreatorApplyRequest req) {
        Member applicant = lockApplicant(memberId);
        creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId).ifPresent(latest -> {
            if (!canReapply(latest, applicant.getRole())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 새 크리에이터 신청을 할 수 없습니다.");
            }
        });
        String introduction = req.introduction() == null ? "" : req.introduction().strip();
        CreatorApply application = creatorApplyRepository.save(new CreatorApply(applicant, req.name(), req.homepage(), req.email(),
                introduction.isEmpty() ? null : introduction));
        activities.save(new MemberActivity(memberId, RecentActivity.Type.APPLICATION_SUBMITTED));
        CommitLog.info(log, "event=creator.application.submitted applicationId={} memberId={} status={}",
                application.getId(), memberId, application.getStatus());
    }

    /** 회원의 최근 크리에이터 신청 정보를 조회합니다. */
    @Transactional(readOnly = true)
    public CreatorApplyResponse findCreatorApply(Long memberId) {
        Role role = memberRepository.findByIdAndDeletedAtIsNull(memberId).map(Member::getRole).orElse(null);
        return creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .filter(application -> application.getStatus() != ApplyStatus.CANCELED)
                .map(application -> applicationResponse(application, role))
                .orElseGet(() -> new CreatorApplyResponse(null));
    }

    /** 신청자 본인의 대기 중인 신청을 취소합니다. */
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
        CommitLog.info(log, "event=creator.application.canceled applicationId={} memberId={} status={}",
                applicationId, memberId, application.getStatus());
        return new CreatorApplyResponse(null);
    }

    /** 취소할 수 없는 신청 상태를 나타내는 예외를 생성합니다. */
    private ResponseStatusException cancellationConflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "최신 심사 대기 신청만 취소할 수 있습니다.");
    }

    /** 신청자가 반려 결과를 확인한 사실을 기록합니다. */
    @Transactional
    public CreatorApplyResponse acknowledgeRejection(Long memberId, Long applicationId) {
        lockApplicant(memberId);
        CreatorApply latest = creatorApplyRepository.findFirstByMemberIdOrderByCreatedAtDescIdDesc(memberId)
                .filter(record -> record.getId().equals(applicationId) && record.getStatus() == ApplyStatus.REJECTED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "확인할 수 있는 최신 거절 신청이 없습니다."));
        if (latest.getRejectionAcknowledgedAt() == null) {
            latest.acknowledgeRejection();
            CommitLog.info(log, "event=creator.application.rejection_acknowledged applicationId={} memberId={}",
                    applicationId, memberId);
        }
        return applicationResponse(latest, Role.USER);
    }

    /** 최근 신청 상태와 회원 역할로 재신청 가능 여부를 판단합니다. */
    private boolean canReapply(CreatorApply application, Role role) {
        return role == Role.USER && switch (application.getStatus()) {
            case CANCELED, ACCEPTED -> true;
            case REJECTED -> application.getRejectionAcknowledgedAt() != null;
            case PENDING -> false;
        };
    }

    /** 신청 정보와 재신청 가능 여부를 응답으로 변환합니다. */
    private CreatorApplyResponse applicationResponse(CreatorApply application, Role role) {
        return new CreatorApplyResponse(new CreatorApplyResponse.Application(
                application.getId(), application.getStatus(), application.getCreatedAt(),
                application.getRejectionAcknowledgedAt() != null, canReapply(application, role)));
    }

    /** 활성 회원의 행을 잠그고 일반 회원 권한을 확인합니다. */
    private Member lockApplicant(Long memberId) {
        Member member = memberRepository.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "유저를 찾을 수 없습니다."));
        if (member.getRole() != Role.USER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "일반 회원만 크리에이터 신청을 처리할 수 있습니다.");
        }
        return member;
    }
}
