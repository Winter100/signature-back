package com.project.sign.member.controller;

import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.service.AdminPlatformService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/platforms")
@RequiredArgsConstructor
public class AdminPlatformController {
    private final AdminPlatformService platforms;

    @GetMapping
    public ResponseEntity<List<CreatorPlatformResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(platforms.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatorPlatformResponse add(@Valid @RequestBody NameRequest request) {
        return platforms.add(request.value());
    }

    @PutMapping("/{id}")
    public CreatorPlatformResponse rename(@PathVariable Long id, @Valid @RequestBody NameRequest request) {
        return platforms.rename(id, request.value());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        platforms.delete(id);
    }

    @PutMapping("/order")
    public List<CreatorPlatformResponse> reorder(@Valid @RequestBody OrderRequest request) {
        return platforms.reorder(request.expectedPlatformIds(), request.platformIds());
    }

    public record NameRequest(@NotBlank @Size(max = 255) String value) {
    }

    public record OrderRequest(
            @NotNull List<@NotNull @Positive Long> expectedPlatformIds,
            @NotNull List<@NotNull @Positive Long> platformIds
    ) {
    }
}
