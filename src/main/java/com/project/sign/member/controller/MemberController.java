package com.project.sign.member.controller;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.dtos.*;
import com.project.sign.member.service.MemberService;
import com.project.sign.security.TokenUtil;
import com.project.sign.storage.service.MemberImageStorage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
    public static final String CREATOR = MEMBER_PATH + "/creator";
    public static final String ALLOW_CREATOR_PATH = MEMBER_PATH + "/allow/creators";
    public static final String PROFILE_PATH = MEMBER_PATH + "/profile";
    public static final String PUBLIC_PROFILE_IMAGE = MemberImageUrls.PROFILE_PATH + "/{key}";

    private final MemberService memberService;
    private final MemberImageStorage images;

    @GetMapping(PUBLIC_PROFILE_IMAGE)
    public ResponseEntity<byte[]> profileImage(@PathVariable("key") UUID key) {
        return images.read(key).response();
    }

    /**
     * 유저용
     * 프로필 조회
     */
    @GetMapping(PROFILE_PATH)
    public MemberProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return memberService.profile(TokenUtil.parseId(jwt));
    }

    /**
     * 유저용
     * Todo 내정보 수정
     */
    @PutMapping(PROFILE_PATH)
    public ResponseEntity<SimpleMemberResponse> updateProfile(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateProfileRequest request) {
        return ResponseEntity.ok()
                .body(memberService.updateProfile(TokenUtil.parseId(jwt), request));
    }

    /**
     * 간단한 유저 정보 조회
     * 새로고침용
     */
    @GetMapping(path = MEMBER_SIMPLE)
    public ResponseEntity<SimpleMemberResponse> simpleMember(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(memberService.simpleMember(TokenUtil.parseId(jwt)));
    }

    /**
     * 마이페이지에 들어갈 활동 요약
     */
    @GetMapping(path = MEMBER_SUMMARY)
    public ResponseEntity<PlaySummaryResponse> myPlaySummary(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(memberService.playSummary(TokenUtil.parseId(jwt)));
    }

    /**
     * 사인 요청을 허락한 크리에이터 목록 조회
     */
    @GetMapping(path = ALLOW_CREATOR_PATH)
    public ResponseEntity<List<AllowSignCreatorResponse>> findAllByAllowSignCreator() {
        return ResponseEntity.ok(memberService.findAllByAllowSignCreator());
    }

    /**
     * 크리에이터 신청
     * 멤버에서 크리에이터가 되기 위해 신청
     */
    @PreAuthorize("hasRole('USER')")
    @PostMapping(path = CREATOR)
    public ResponseEntity<Void> creatorApply(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreatorApplyRequest req
    ) {
        memberService.creatorApply(TokenUtil.parseId(jwt), req);

        return ResponseEntity.noContent().build();
    }

    /**
     * 크리에이터 신청 여부 조회
     */
    @PreAuthorize("hasRole('USER')")
    @GetMapping(path = CREATOR)
    public ResponseEntity<Boolean> findCreatorApply(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok(memberService.findCreatorApply(TokenUtil.parseId(jwt)));
    }


}
