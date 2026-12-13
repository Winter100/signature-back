package com.project.sign.storage.controller;

import com.project.sign.security.TokenUtil;
import com.project.sign.storage.dtos.CompleteImageUploadResponse;
import com.project.sign.storage.dtos.ImageUploadRequest;
import com.project.sign.storage.dtos.ImageUploadResponse;
import com.project.sign.storage.service.ImageUploadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty("storage.r2.bucket")
public class StorageController {
    public static final String UPLOADS_PATH = "/api/v1/storage/uploads";
    public static final String COMPLETE_UPLOAD_PATH = UPLOADS_PATH + "/{key}/complete";

    private final ImageUploadService imageUploadService;

    /** 이미지 업로드용 서명 URL을 발급합니다. */
    @PostMapping(path = UPLOADS_PATH)
    ResponseEntity<ImageUploadResponse> issue(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ImageUploadRequest request) {
        Long memberId = TokenUtil.parseId(jwt);
        ImageUploadResponse issued = imageUploadService.issue(
                memberId, request.purpose(), request.contentType(), request.contentLength());
        return ResponseEntity.status(HttpStatus.CREATED).body(issued);
    }

    /** 이미지 업로드 완료를 확인합니다. */
    @PostMapping(path = COMPLETE_UPLOAD_PATH)
    ResponseEntity<CompleteImageUploadResponse> complete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("key") UUID key) {
        Long memberId = TokenUtil.parseId(jwt);
        imageUploadService.complete(memberId, key);
        return ResponseEntity.ok().body(new CompleteImageUploadResponse(key));
    }
}
