package com.project.sign.sign.dtos;

/**
 * 저장용 사인 수정
 */
public record SignatureUpdateRequest(
        String description,
        Boolean publicStatus
) {
}
