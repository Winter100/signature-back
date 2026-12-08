package com.project.sign.sign.dtos;

import jakarta.validation.constraints.Size;

/**
 * 저장용 사인 수정
 */
public record SignatureUpdateRequest(
        @Size(max = 255) String description,
        Boolean publicStatus
) {
}
