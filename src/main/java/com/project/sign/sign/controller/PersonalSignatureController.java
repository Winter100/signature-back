package com.project.sign.sign.controller;

import com.project.sign.security.TokenUtil;
import com.project.sign.sign.service.PersonalSignatureService;
import com.project.sign.storage.service.SignatureImageStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/signatures")
@RequiredArgsConstructor
public class PersonalSignatureController {
    public record CreateRequest(@NotNull UUID imageKey, Boolean representative, @NotNull JsonNode recording,
                                @Size(max = 50) String title, @Size(max = 255) String description) {}
    public record UpdateRequest(@Size(max = 50) String title, @Size(max = 255) String description) {}
    public record Created(Long id) {}

    private final PersonalSignatureService signatures;
    private final SignatureImageStorage images;

    @GetMapping
    public ResponseEntity<List<PersonalSignatureService.Summary>> list(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(signatures.list(TokenUtil.parseId(jwt)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PersonalSignatureService.Detail> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(signatures.detail(TokenUtil.parseId(jwt), id));
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return images.readPersonal(TokenUtil.parseId(jwt), id).response();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest request) {
        return new Created(signatures.create(TokenUtil.parseId(jwt), request.imageKey(),
                Boolean.TRUE.equals(request.representative()), request.recording(), request.title(), request.description()));
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                       @Valid @RequestBody UpdateRequest request) {
        signatures.update(TokenUtil.parseId(jwt), id, request.title(), request.description());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        signatures.delete(TokenUtil.parseId(jwt), id);
    }

    @PutMapping("/{id}/representative")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void representative(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        signatures.setRepresentative(TokenUtil.parseId(jwt), id);
    }

    @DeleteMapping("/{id}/representative")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearRepresentative(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        signatures.clearRepresentative(TokenUtil.parseId(jwt), id);
    }
}
