package com.project.sign.sign.controller;

import com.project.sign.security.TokenUtil;
import com.project.sign.sign.dtos.*;
import com.project.sign.sign.entities.Status;
import com.project.sign.sign.service.SentGiftQueryService;
import com.project.sign.sign.service.SignService;
import com.project.sign.storage.service.SignatureImageStorage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController()
@RequiredArgsConstructor
public class SignController {

    public static final String SIGN_PATH = "/api/v1/sign";
    public static final String SIGN_ID_PATH = SIGN_PATH + "/{id}";
    public static final String SIGN_LIST = SIGN_PATH + "/gift";
    public static final String SENT_GIFTS = SIGN_PATH + "/gifts/sent";
    public static final String SIGN_REQUEST = SIGN_PATH + "/request";
    public static final String SIGN_GIFT = SIGN_REQUEST + "/{requestId}/gift";
    public static final String SIGN_REJECT = SIGN_REQUEST + "/{requestId}/reject";
    public static final String SIGN_REQUEST_LIST = SIGN_REQUEST + "/fan";
    public static final String SIGN_REQUEST_CREATOR = SIGN_REQUEST + "/{id}";

    private final SignService signService;
    private final SentGiftQueryService sentGiftQueries;
    private final SignatureImageStorage signatureImages;

    /** 보관 중인 사인의 이미지 바이트를 반환합니다. */
    @GetMapping(path = SIGN_ID_PATH + "/image")
    public ResponseEntity<byte[]> getOwnedImage(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return signatureImages.read(TokenUtil.parseId(jwt), id).response();
    }

    /** 크리에이터가 보낸 선물 사인 목록을 페이지 단위로 조회합니다. */
    @GetMapping(SENT_GIFTS)
    public ResponseEntity<SentGiftPage> sentGifts(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sentGiftQueries.sentGifts(TokenUtil.parseId(jwt), page, size));
    }

    /** 크리에이터가 보낸 선물 사인의 상세 정보를 조회합니다. */
    @GetMapping(SENT_GIFTS + "/{id}")
    public ResponseEntity<SentGiftPage.Detail> sentGiftDetail(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sentGiftQueries.sentGiftDetail(TokenUtil.parseId(jwt), id));
    }

    /** 크리에이터가 보낸 선물 사인의 이미지 바이트를 반환합니다. */
    @GetMapping(SENT_GIFTS + "/{id}/image")
    public ResponseEntity<byte[]> sentGiftImage(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return sentGiftQueries.sentGiftImage(TokenUtil.parseId(jwt), id).response();
    }

    /** 지정한 크리에이터에게 오늘 보낸 사인 요청을 조회합니다. */
    @GetMapping(path = SIGN_REQUEST_CREATOR + "/today")
    public ResponseEntity<TodaySignRequestResponse> findTodayRequest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Long creatorId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findTodayRequest(TokenUtil.parseId(jwt), creatorId));
    }

    /** 팬이 크리에이터에게 사인을 요청합니다. */
    @PostMapping(path = SIGN_REQUEST_CREATOR)
    public ResponseEntity<Void> signRequest(
            @Valid @RequestBody SignRequestDto signRequestDto,
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Long creatorId) {
        Long fanId = TokenUtil.parseId(jwt);
        signService.signRequest(signRequestDto, fanId, creatorId);

        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /** 크리에이터가 요청한 팬에게 사인을 선물합니다. */
    @PostMapping(path = SIGN_GIFT)
    public ResponseEntity<Void> signGift(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SignGiftRequest signGiftRequest,
            @PathVariable("requestId") Long requestId
    ) {
        signService.gift(signGiftRequest, TokenUtil.parseId(jwt), requestId);
        return ResponseEntity.noContent().build();
    }

    /** 크리에이터가 받은 사인 요청을 거절합니다. */
    @PutMapping(SIGN_REJECT)
    public ResponseEntity<Void> rejectSignRequest(
            @AuthenticationPrincipal Jwt jwt, @PathVariable Long requestId) {
        signService.rejectSignRequest(TokenUtil.parseId(jwt), requestId);
        return ResponseEntity.noContent().build();
    }

    // TODO 사인 요청 전용 dto 생성하기
    /** 크리에이터가 받은 사인 요청 목록을 조회합니다. */
    @GetMapping(path = SIGN_REQUEST)
    public ResponseEntity<List<SignatureRequestResponseCreatorDto>> findAllByCreatorRequestSignList(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("status") Status status
    ) {
        Long creatorId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllByCreatorRequestSignList(creatorId, status));
    }

    /** 팬이 보낸 사인 요청 목록을 조회합니다. */
    @GetMapping(path = SIGN_REQUEST_LIST)
    public ResponseEntity<List<SignatureRequestResponseFanDto>> findAllByFanRequestSignList(
            @AuthenticationPrincipal Jwt jwt
    ){
        Long fanId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllByFanRequestSignList(fanId));
    }

    /** 팬이 보낸 전체 사인 요청 이력을 페이지 단위로 조회합니다. */
    @GetMapping(SIGN_REQUEST_LIST + "/history")
    public ResponseEntity<SentRequestPage> sentRequestHistory(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.sentRequestHistory(TokenUtil.parseId(jwt), page, size));
    }

    /** 회원이 보관 중인 사인 목록을 조회합니다. */
    @GetMapping(path = SIGN_LIST)
    public ResponseEntity<List<StoredSignatureResponse>> findAllSignatureByOwnerId(
            @AuthenticationPrincipal Jwt jwt
) {
        Long ownerId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllSignatureByOwnerId(ownerId));
    }


    // TODO 보관 사인 상세 조회 API 구현


    /** 보관 중인 사인의 설명과 공개 설정을 수정합니다. */
    @PutMapping(path = SIGN_ID_PATH)
    public ResponseEntity<Void> update(
            @PathVariable("id") Long signId,
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SignatureUpdateRequest signUpdateRequest
    ) {
        Long requestMemberId = TokenUtil.parseId(jwt);
        signService.update(signUpdateRequest, signId, requestMemberId);

        return ResponseEntity.noContent().build();
    }

    /** 보관 중인 사인을 삭제합니다. */
    @DeleteMapping(path = SIGN_ID_PATH)
    public ResponseEntity<Void> remove(
            @PathVariable("id") Long signId,
            @AuthenticationPrincipal Jwt jwt) {
        Long ownerId = TokenUtil.parseId(jwt);
        signService.remove(signId, ownerId);

        return ResponseEntity.noContent().build();
    }
}
