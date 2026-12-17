package com.project.sign.sign.controller;

import com.project.sign.security.TokenUtil;
import com.project.sign.sign.dtos.BackgroundDesign;
import com.project.sign.sign.service.SignatureBackgroundService;
import com.project.sign.sign.service.SignatureBackgroundService.Background;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/me/signature-backgrounds")
@PreAuthorize("hasRole('CREATOR')")
@RequiredArgsConstructor
public class SignatureBackgroundController {
    public record SaveRequest(@NotBlank @Size(max = 50) String title, @NotNull @Valid BackgroundDesign design) {}

    private final SignatureBackgroundService backgrounds;

    @GetMapping
    public ResponseEntity<List<Background>> list(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(backgrounds.list(TokenUtil.parseId(jwt)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Background create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SaveRequest request) {
        return backgrounds.create(TokenUtil.parseId(jwt), request.title(), request.design());
    }

    @PutMapping("/{id}")
    public Background update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                             @Valid @RequestBody SaveRequest request) {
        return backgrounds.update(TokenUtil.parseId(jwt), id, request.title(), request.design());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        backgrounds.delete(TokenUtil.parseId(jwt), id);
    }
}
