package com.project.sign.member.controller;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.*;
import com.project.sign.member.service.MemberService;
import com.project.sign.security.TokenUtil;
import com.project.sign.storage.service.MemberImageStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class MemberController {

    public static final String MEMBER_PATH = "/api/v1/member";
    public static final String MEMBER_SIMPLE = MEMBER_PATH + "/simple";
    public static final String MEMBER_SUMMARY = MEMBER_PATH + "/summary";
    public static final String ALLOW_CREATOR_PATH = MEMBER_PATH + "/allow/creators";
    public static final String REQUESTABLE_CREATOR_PAGE = ALLOW_CREATOR_PATH + "/page";
    public static final String REQUESTABLE_CREATOR_DETAIL = ALLOW_CREATOR_PATH + "/{creatorId}";
    public static final String PROFILE_PATH = MEMBER_PATH + "/profile";
    public static final String PUBLIC_PROFILE_IMAGE = MemberImageUrls.PROFILE_PATH + "/{key}";
    public static final String PUBLIC_PLATFORM_IMAGE = MemberImageUrls.PLATFORM_PATH + "/{key}";

    private final MemberService memberService;
    private final MemberImageStorage images;

    /** 프로필 이미지의 바이트를 반환합니다. */
    @GetMapping(PUBLIC_PROFILE_IMAGE)
    public ResponseEntity<byte[]> profileImage(@PathVariable("key") UUID key) {
        return images.read(key).response();
    }

    /** 플랫폼 이미지의 바이트를 반환합니다. */
    @GetMapping(PUBLIC_PLATFORM_IMAGE)
    public ResponseEntity<byte[]> platformImage(@PathVariable("key") UUID key) {
        return images.readPlatformMark(key).response();
    }

    /** 로그인한 회원의 프로필을 조회합니다. */
    @GetMapping(PROFILE_PATH)
    public MemberProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return memberService.profile(TokenUtil.parseId(jwt));
    }

    /** 로그인한 회원의 프로필을 수정합니다. */
    @PutMapping(PROFILE_PATH)
    public ResponseEntity<SimpleMemberResponse> updateProfile(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok()
                .body(memberService.updateProfile(TokenUtil.parseId(jwt), request));
    }

    /** 로그인한 회원의 기본 정보를 조회합니다. */
    @GetMapping(path = MEMBER_SIMPLE)
    public ResponseEntity<SimpleMemberResponse> simpleMember(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(memberService.simpleMember(TokenUtil.parseId(jwt)));
    }

    /** 로그인한 회원의 사인 활동 요약을 조회합니다. */
    @GetMapping(path = MEMBER_SUMMARY)
    public ResponseEntity<PlaySummaryResponse> myPlaySummary(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(memberService.playSummary(TokenUtil.parseId(jwt)));
    }

    /** 사인 요청을 받는 크리에이터 목록을 조회합니다. */
    @GetMapping(path = ALLOW_CREATOR_PATH)
    public ResponseEntity<List<AllowSignCreatorResponse>> findAllByAllowSignCreator() {
        return ResponseEntity.ok(memberService.findAllByAllowSignCreator());
    }

    /** 사인 요청 가능 크리에이터를 페이지 단위로 조회합니다. */
    @GetMapping(REQUESTABLE_CREATOR_PAGE)
    public ResponseEntity<RequestableCreatorPage> requestableCreators(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "12") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Positive Long platformId,
            @RequestParam(defaultValue = "") String nickname) {
        Long viewerId = jwt == null ? null : TokenUtil.parseId(jwt);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(memberService.requestableCreators(page, size, platformId, viewerId, nickname));
    }

    /** 사인 요청 가능 크리에이터 한 명을 조회합니다. */
    @GetMapping(REQUESTABLE_CREATOR_DETAIL)
    public ResponseEntity<AllowSignCreatorResponse> requestableCreator(@PathVariable Long creatorId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(memberService.requestableCreator(creatorId));
    }
}
