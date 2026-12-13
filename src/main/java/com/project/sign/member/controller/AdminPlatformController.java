package com.project.sign.member.controller;

import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.service.AdminPlatformService;
import com.project.sign.security.TokenUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/platforms")
@RequiredArgsConstructor
public class AdminPlatformController {
    private final AdminPlatformService platforms;

    /** 관리자용 플랫폼 목록을 조회합니다. */
    @GetMapping
    public ResponseEntity<List<CreatorPlatformResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(platforms.list());
    }

    /** 플랫폼을 추가합니다. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatorPlatformResponse add(@Valid @RequestBody NameRequest request) {
        return platforms.add(request.value());
    }

    /** 플랫폼 이름을 변경합니다. */
    @PutMapping("/{id}")
    public CreatorPlatformResponse rename(@PathVariable Long id, @Valid @RequestBody NameRequest request) {
        return platforms.rename(id, request.value());
    }

    /** 플랫폼 이미지를 등록하거나 교체합니다. */
    @PutMapping("/{id}/image")
    public CreatorPlatformResponse setImage(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                            @Valid @RequestBody ImageRequest request) {
        return platforms.setImage(TokenUtil.parseId(jwt), id, request.imageKey());
    }

    /** 플랫폼 이미지를 제거합니다. */
    @DeleteMapping("/{id}/image")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeImage(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        platforms.removeImage(TokenUtil.parseId(jwt), id);
    }

    /** 플랫폼을 삭제합니다. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        platforms.delete(id);
    }

    /** 플랫폼 표시 순서를 변경합니다. */
    @PutMapping("/order")
    public List<CreatorPlatformResponse> reorder(@Valid @RequestBody OrderRequest request) {
        return platforms.reorder(request.expectedPlatformIds(), request.platformIds());
    }

    public record NameRequest(@NotBlank @Size(max = 255) String value) {
    }

    public record ImageRequest(@NotNull UUID imageKey) {
    }

    public record OrderRequest(
            @NotNull List<@NotNull @Positive Long> expectedPlatformIds,
            @NotNull List<@NotNull @Positive Long> platformIds
    ) {
    }
}
