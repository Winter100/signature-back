package com.project.sign.member.controller;

import com.project.sign.member.dtos.AllowSignRequest;
import com.project.sign.member.dtos.CreatorApplyRequest;
import com.project.sign.member.dtos.CreatorApplyResponse;
import com.project.sign.member.dtos.CreatorPlatformUpdateRequest;
import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.service.CreatorApplicationService;
import com.project.sign.member.service.CreatorService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class CreatorController {
    public static final String CREATOR_PATH = "/api/v1/member/creator";
    public static final String ALLOW_SIGN_PATH = CREATOR_PATH + "/sign";
    public static final String PLATFORM = CREATOR_PATH + "/platforms";

    private final CreatorService creators;
    private final CreatorApplicationService applications;

    /** 크리에이터의 사인 요청 수신 설정을 변경합니다. */
    @PreAuthorize("hasRole('CREATOR')")
    @PostMapping(path = ALLOW_SIGN_PATH)
    public ResponseEntity<Void> changeAllowSign(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AllowSignRequest sign
    ){
        Long creatorId = TokenUtil.parseId(jwt);
        creators.changeAllowSign(creatorId, sign.apply());

        return ResponseEntity.noContent().build();
    }

    /** 크리에이터가 선택한 플랫폼을 변경합니다. */
    @PreAuthorize("hasRole('CREATOR')")
    @PutMapping(path = PLATFORM)
    public ResponseEntity<Void> changePlatform(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreatorPlatformUpdateRequest req

            ){
        creators.changePlatform(TokenUtil.parseId(jwt), req.lists());
        return ResponseEntity.noContent().build();
    }

    /** 선택 가능한 플랫폼 목록을 조회합니다. */
    @GetMapping(path = PLATFORM)
    public ResponseEntity<List<CreatorPlatformResponse>> findAllPlatform() {
        return ResponseEntity.ok(creators.findAllPlatform());
    }

    /** 크리에이터가 선택한 플랫폼 목록을 조회합니다. */
    @PreAuthorize("hasRole('CREATOR')")
    @GetMapping(path = PLATFORM + "/me")
    public ResponseEntity<CreatorPlatformResponse.Selection> findMyPlatforms(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(creators.findMyPlatforms(TokenUtil.parseId(jwt)));
    }

    /** 크리에이터 신청을 접수합니다. */
    @PreAuthorize("hasRole('USER')")
    @PostMapping(path = CREATOR_PATH)
    public ResponseEntity<Void> creatorApply(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreatorApplyRequest req
    ) {
        applications.creatorApply(TokenUtil.parseId(jwt), req);

        return ResponseEntity.noContent().build();
    }

    /** 로그인한 회원의 크리에이터 신청 상태를 조회합니다. */
    @PreAuthorize("hasRole('USER')")
    @GetMapping(path = CREATOR_PATH)
    public ResponseEntity<CreatorApplyResponse> findCreatorApply(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(applications.findCreatorApply(TokenUtil.parseId(jwt)));
    }

    /** 대기 중인 크리에이터 신청을 취소합니다. */
    @PreAuthorize("hasRole('USER')")
    @PutMapping(path = CREATOR_PATH + "/{applicationId}/cancel")
    public ResponseEntity<CreatorApplyResponse> cancelApplication(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long applicationId
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(applications.cancelApplication(TokenUtil.parseId(jwt), applicationId));
    }

    /** 크리에이터 신청의 반려 확인을 처리합니다. */
    @PreAuthorize("hasRole('USER')")
    @PutMapping(path = CREATOR_PATH + "/{applicationId}/acknowledgement")
    public ResponseEntity<CreatorApplyResponse> acknowledgeRejection(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long applicationId
    ) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(applications.acknowledgeRejection(TokenUtil.parseId(jwt), applicationId));
    }
}
