package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class AdminCreator {
    private AdminCreator() {}

    public record Profile(Long id, String nickname, String profileImage, Role role, boolean acceptingRequests,
                          List<CreatorPlatformResponse> platforms, Instant createdAt) {}

    public record Directory(List<Profile> items, long totalCount, int totalPages) {}

    public record Statistics(long received, long completed, long rejected, long pending, long gifted) {}

    public record Detail(Profile profile, Statistics statistics) {}

    public record Approval(String name, String homepage, String email, String introduction,
                           Instant submittedAt, String decisionReason, Instant approvedAt) {}

    public record RoleUpdate(@NotNull Role role, @NotBlank @Size(max = 500) String reason) {}

    public record RoleChange(Long id, Long administratorId, String administratorNickname, Role previousRole,
                             Role nextRole, String reason, Instant changedAt) {}
}
