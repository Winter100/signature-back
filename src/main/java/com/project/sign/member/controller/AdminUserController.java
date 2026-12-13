package com.project.sign.member.controller;

import com.project.sign.member.dtos.AdminCreator;
import com.project.sign.member.dtos.AdminUser;
import com.project.sign.member.entities.Role;
import com.project.sign.member.service.AdminCreatorService;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {
    private final AdminCreatorService users;

    /** 닉네임으로 관리자용 일반 회원 목록을 조회합니다. */
    @GetMapping
    public ResponseEntity<AdminCreator.Directory> list(
            @RequestParam(defaultValue = "USER") AdminUser.DirectoryRole role,
            @RequestParam(defaultValue = "") @Size(max = 255) String nickname,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        Role memberRole = role == AdminUser.DirectoryRole.CREATOR ? Role.CREATOR : Role.USER;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.list(memberRole, nickname, page));
    }

    /** 관리자용 회원 상세 정보를 조회합니다. */
    @GetMapping("/{id}")
    public ResponseEntity<AdminUser.Detail> detail(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.userDetail(id));
    }
}
