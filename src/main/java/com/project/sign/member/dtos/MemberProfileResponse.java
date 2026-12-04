package com.project.sign.member.dtos;

import java.time.Instant;

public record MemberProfileResponse(String email, String profileImage, Instant createdAt, Instant updatedAt) {}
