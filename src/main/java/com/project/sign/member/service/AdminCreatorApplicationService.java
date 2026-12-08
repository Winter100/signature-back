package com.project.sign.member.service;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.AdminCreatorApplication;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.CreatorApplyRepository;
import com.project.sign.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminCreatorApplicationService {
    private final CreatorApplyRepository applications;
    private final MemberRepository members;
    private final MemberImageUrls imageUrls;

    @Transactional(readOnly = true)
    public List<AdminCreatorApplication.Summary> list(ApplyStatus status) {
        return applications.findSummariesByStatus(status).stream()
                .map(row -> new AdminCreatorApplication.Summary(
                        row.id(), row.name(), row.currentNickname(), imageUrls.profile(row.profileImageKey()),
                        row.currentRole(), row.status(), row.createdAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminCreatorApplication.Detail detail(Long id) {
        return toDetail(applications.findById(id).orElseThrow(this::notFound));
    }

    @Transactional
    public AdminCreatorApplication.Detail decide(Long id, AdminCreatorApplication.DecisionRequest request) {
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
            promoteApplicant(applicant.getId());
        }

        String reason = request.reason() == null ? "" : request.reason().strip();
        application.recordDecision(status, reason.isEmpty() ? null : reason);
        return toDetail(application);
    }

    private void promoteApplicant(Long memberId) {
        Member member = members.findActiveByIdForUpdate(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "활성 신청자만 승인할 수 있습니다."));
        if (member.getRole() != Role.USER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "일반 회원의 신청만 승인할 수 있습니다.");
        }
        member.promoteToCreator();
    }

    private AdminCreatorApplication.Detail toDetail(CreatorApply application) {
        Member member = application.getMember();
        boolean active = member != null && member.getDeletedAt() == null;
        return new AdminCreatorApplication.Detail(
                application.getId(), application.getName(), active ? member.getNickname() : null,
                active ? imageUrls.profile(member.getProfileImageKey()) : null,
                active ? member.getRole() : null,
                application.getHomepage(), application.getEmail(), application.getStatus(),
                application.getCreatedAt(), application.getDecisionReason());
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "크리에이터 신청을 찾을 수 없습니다.");
    }
}
