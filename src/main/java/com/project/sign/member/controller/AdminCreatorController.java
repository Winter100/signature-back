package com.project.sign.member.controller;

import com.project.sign.member.dtos.AdminCreator;
import com.project.sign.member.service.AdminCreatorService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/creators")
@RequiredArgsConstructor
public class AdminCreatorController {
    private final AdminCreatorService creators;

    /** 닉네임으로 관리자용 크리에이터 목록을 조회합니다. */
    @GetMapping
    public ResponseEntity<AdminCreator.Directory> list(
            @RequestParam(defaultValue = "") @Size(max = 255) String nickname,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(creators.list(nickname, page));
    }

    /** 관리자용 크리에이터 상세 정보를 조회합니다. */
    @GetMapping("/{id}")
    public ResponseEntity<AdminCreator.Detail> detail(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(creators.detail(id));
    }

    /** 크리에이터의 승인 정보를 조회합니다. */
    @GetMapping("/{id}/approval")
    public ResponseEntity<AdminCreator.Approval> approval(@PathVariable Long id) {
        return creators.approval(id)
                .map(approval -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(approval))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    /** 크리에이터의 역할 변경 이력을 조회합니다. */
    @GetMapping("/{id}/role-changes")
    public ResponseEntity<List<AdminCreator.RoleChange>> history(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(creators.history(id));
    }

    /** 관리자가 지정한 회원의 역할을 변경합니다. */
    @PutMapping("/{id}/role")
    public ResponseEntity<Void> updateRole(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody AdminCreator.RoleUpdate update) {
        creators.changeRole(id, TokenUtil.parseId(jwt), update);
        return ResponseEntity.noContent().build();
    }
}
