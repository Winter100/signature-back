package com.project.sign.member.dtos;

/**
 * 내가 요청한 사인 횟수
 * 받은 사인 갯수
 */
public record PlaySummaryResponse(
        Long signRequestCount,
        Long savedSignCount,
        Long receivedSignRequestCount
) {
}
