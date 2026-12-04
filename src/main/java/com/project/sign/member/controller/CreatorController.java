package com.project.sign.member.controller;

import com.project.sign.member.dtos.AllowSignRequest;
import com.project.sign.member.dtos.CreatorPlatformUpdateRequest;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.service.CreatorService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

     /**
     * 크리에이터가 사인 요청을 받을지 말지 변경
     */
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

    /**
     * 플랫폼 목록 조회
     */
    @GetMapping(path = PLATFORM)
    public ResponseEntity<List<Platform>> findAllPlatform(){
        return ResponseEntity.ok().body(creators.findAllPlatform());
    }

    /**
     * 크리에이터의 플랫폼 수정
     */
    @PreAuthorize("hasRole('CREATOR')")
    @PutMapping(path = PLATFORM)
    public ResponseEntity<Void> changePlatform(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreatorPlatformUpdateRequest req

            ){
        creators.changePlatform(TokenUtil.parseId(jwt), req.lists());
        return ResponseEntity.noContent().build();
    }
}
