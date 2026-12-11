package com.project.sign.member.dtos;

import com.project.sign.member.entities.ApplyStatus;

import java.time.Instant;

public record CreatorApplyResponse(Application application) {
    public record Application(Long id, ApplyStatus status, Instant createdAt, boolean rejectionAcknowledged, boolean canReapply) {
    }
}
