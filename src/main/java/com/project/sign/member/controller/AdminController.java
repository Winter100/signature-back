package com.project.sign.member.controller;

import com.project.sign.member.dtos.AdminCreatorApplication;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.service.AdminCreatorApplicationService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/creator-applications")
@RequiredArgsConstructor
public class AdminController {
    private final AdminCreatorApplicationService applications;

    /** 신청 상태별 크리에이터 신청 목록을 조회합니다. */
    @GetMapping
    public ResponseEntity<List<AdminCreatorApplication.Summary>> list(
            @RequestParam(defaultValue = "PENDING") ApplyStatus status) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.list(status));
    }

    /** 미열람 크리에이터 신청 수를 조회합니다. */
    @GetMapping("/unread-count")
    public ResponseEntity<AdminCreatorApplication.UnreadCount> unreadCount() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.unreadCount());
    }

    /** 크리에이터 신청 상세를 조회합니다. */
    @GetMapping("/{id}")
    public ResponseEntity<AdminCreatorApplication.Detail> detail(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.detail(id));
    }

    /** 크리에이터 신청을 열람 상태로 표시합니다. */
    @PutMapping("/{id}/viewed")
    public ResponseEntity<AdminCreatorApplication.Detail> markViewed(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.markViewed(id));
    }

    /** 크리에이터 신청을 승인하거나 반려합니다. */
    @PutMapping("/{id}/decision")
    public ResponseEntity<AdminCreatorApplication.Detail> decide(
            @AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody AdminCreatorApplication.DecisionRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(applications.decide(id, TokenUtil.parseId(jwt), request));
    }
}
