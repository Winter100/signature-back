package com.project.sign.member.controller;

import com.project.sign.member.dtos.AdminCreatorApplication;
import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.service.AdminCreatorApplicationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/creator-applications")
@RequiredArgsConstructor
public class AdminController {
    private final AdminCreatorApplicationService applications;

    @GetMapping
    public ResponseEntity<List<AdminCreatorApplication.Summary>> list(
            @RequestParam(defaultValue = "PENDING") ApplyStatus status) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.list(status));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminCreatorApplication.Detail> detail(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.detail(id));
    }

    @PutMapping("/{id}/decision")
    public ResponseEntity<AdminCreatorApplication.Detail> decide(
            @PathVariable Long id, @Valid @RequestBody AdminCreatorApplication.DecisionRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(applications.decide(id, request));
    }
}
