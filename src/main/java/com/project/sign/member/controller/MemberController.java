package com.project.sign.member.controller;

import com.project.sign.member.dtos.AllowSignCreatorResponse;
import com.project.sign.member.dtos.AllowSignRequest;
import com.project.sign.member.service.MemberService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class MemberController {

    public static final String MEMBER_PATH = "/api/v1/member";
    public static final String ALLOW_CREATOR_PATH = MEMBER_PATH+"/allow/creators";
    public static final String CHANGE_SIGN = MEMBER_PATH+"/change/sign";

    private final MemberService memberService;

    /**
     * 사인 요청을 허락한 크리에이터 목록 조회
     */
    @GetMapping(path = ALLOW_CREATOR_PATH)
    public ResponseEntity<List<AllowSignCreatorResponse>> findAllByAllowSignCreator(){

        return ResponseEntity.ok().body(memberService.findAllByAllowSignCreator());
    }

    /**
     * 크리에이터가 사인 요청을 받을지 말지 변경
     */
    @PostMapping(path = CHANGE_SIGN)
    public ResponseEntity<Void> changeAllowSign(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AllowSignRequest sign
            ){
        Long creatorId = TokenUtil.parseId(jwt);
        memberService.changeAllowSign(creatorId, sign.apply());

        return ResponseEntity.noContent().build();
    }
}
