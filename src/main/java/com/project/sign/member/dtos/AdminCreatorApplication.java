package com.project.sign.member.dtos;

import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.Role;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AdminCreatorApplication {
    private AdminCreatorApplication() {
    }

    public record Summary(
            Long id, String name, String currentNickname, String profileImage, Role currentRole,
            ApplyStatus status, Instant createdAt, Instant firstViewedAt
    ) {
    }

    public record Detail(
            Long id, Long memberId, String name, String currentNickname, String profileImage, Role currentRole,
            String homepage, String email, ApplyStatus status,
            Instant createdAt, String decisionReason, String introduction, Instant canceledAt, Instant firstViewedAt
    ) {
    }

    public record UnreadCount(long count) {
    }

    public enum Decision {
        ACCEPTED,
        REJECTED
    }

    public record DecisionRequest(@NotNull Decision status, @Size(max = 500) String reason) {
    }
}
