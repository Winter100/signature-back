package com.project.sign.member.dtos;

import com.project.sign.member.entities.Role;

import java.util.List;

/**
 * 내가 요청한 사인 횟수
 * 받은 사인 갯수
 */
public record PlaySummaryResponse(
        Long signRequestCount,
        Long savedSignCount,
        Long receivedSignRequestCount,
        List<RecentActivity> recentActivities
) {
    public record Counts(Long signRequestCount, Long savedSignCount, Long receivedSignRequestCount, Role role) {
    }
}
