package com.project.sign.sign.controller;

import com.project.sign.security.TokenUtil;
import com.project.sign.sign.dtos.*;
import com.project.sign.sign.entities.Status;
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
    private final SignatureImageStorage signatureImages;

    @GetMapping(path = SIGN_ID_PATH + "/image")
    public ResponseEntity<byte[]> getOwnedImage(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return signatureImages.read(TokenUtil.parseId(jwt), id).response();
    }

    @GetMapping(SENT_GIFTS)
    public ResponseEntity<SentGiftPage> sentGifts(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.sentGifts(TokenUtil.parseId(jwt), page, size));
    }

    @GetMapping(SENT_GIFTS + "/{id}")
    public ResponseEntity<SentGiftPage.Detail> sentGiftDetail(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.sentGiftDetail(TokenUtil.parseId(jwt), id));
    }

    @GetMapping(SENT_GIFTS + "/{id}/image")
    public ResponseEntity<byte[]> sentGiftImage(@AuthenticationPrincipal Jwt jwt, @PathVariable("id") Long id) {
        return signService.sentGiftImage(TokenUtil.parseId(jwt), id).response();
    }

    @GetMapping(path = SIGN_REQUEST_CREATOR + "/today")
    public ResponseEntity<TodaySignRequestResponse> findTodayRequest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Long creatorId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findTodayRequest(TokenUtil.parseId(jwt), creatorId));
    }

    /**
     * - 사인 요청
     * 팬 -> 크리에이터 에게 사인 요청
     */
    @PostMapping(path = SIGN_REQUEST_CREATOR)
    public ResponseEntity<Void> signRequest(
            @Valid @RequestBody SignRequestDto signRequestDto,
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") Long creatorId) {
        Long fanId = TokenUtil.parseId(jwt);
        signService.signRequest(signRequestDto, fanId, creatorId);

        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /**
     * - 크리에이터 -> 팬에게 사인 선물
     */
    @PostMapping(path = SIGN_GIFT)
    public ResponseEntity<Void> signGift(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SignGiftRequest signGiftRequest,
            @PathVariable("requestId") Long requestId
    ) {
        signService.gift(signGiftRequest, TokenUtil.parseId(jwt), requestId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping(SIGN_REJECT)
    public ResponseEntity<Void> rejectSignRequest(
            @AuthenticationPrincipal Jwt jwt, @PathVariable Long requestId) {
        signService.rejectSignRequest(TokenUtil.parseId(jwt), requestId);
        return ResponseEntity.noContent().build();
    }

    /**
     * - 크리에이터가 받은 사인 요청 조회
     * Todo 사인 요청 전용 dto 생성하기
     */
    @GetMapping(path = SIGN_REQUEST)
    public ResponseEntity<List<SignatureRequestResponseCreatorDto>> findAllByCreatorRequestSignList(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("status") Status status
    ) {
        Long creatorId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllByCreatorRequestSignList(creatorId, status));
    }

    /**
     * - 유저가 요청한 사인 요청 조회
     */
    @GetMapping(path = SIGN_REQUEST_LIST)
    public ResponseEntity<List<SignatureRequestResponseFanDto>> findAllByFanRequestSignList(
            @AuthenticationPrincipal Jwt jwt
    ){
        Long fanId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllByFanRequestSignList(fanId));
    }

    /**
     * - 유저가 보관중인 사인 리스트 조회
     */
    @GetMapping(path = SIGN_LIST)
    public ResponseEntity<List<StoredSignatureResponse>> findAllSignatureByOwnerId(
            @AuthenticationPrincipal Jwt jwt
) {
        Long ownerId = TokenUtil.parseId(jwt);

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(signService.findAllSignatureByOwnerId(ownerId));
    }


    /**
     * - 사인 상세 조회
     * Todo
     */

    /**
     * - 사인 생성
     * - 유저가 사인을 생성해 둘 수 있음
     * - 크리에이터, 유저 누구나 가능
     * Todo
     */


    /**
     * - 사인 수정
     */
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

    /**
     * - 사인 삭제
     * - 현재 소유자만 삭제 가능
     */
    @DeleteMapping(path = SIGN_ID_PATH)
    public ResponseEntity<Void> remove(
            @PathVariable("id") Long signId,
            @AuthenticationPrincipal Jwt jwt) {
        Long ownerId = TokenUtil.parseId(jwt);
        signService.remove(signId, ownerId);

        return ResponseEntity.noContent().build();
    }
}
