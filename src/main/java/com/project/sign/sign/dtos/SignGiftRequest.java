package com.project.sign.sign.dtos;

import com.project.sign.sign.entities.Point;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 크리에이터 -> 팬에게 사인 선물
 * 1. 사인 이미지 주소
 * 2. 사인 경로
 * 3. 사인 경로 공개 할지 안할지
 * 4. 제목
 * 5. 팬에게 하고싶은 메시지
 *
 */
public record SignGiftRequest(

        String message, // 팬에게 하는 말

        @NotBlank
        String image, // 사인 이미지

        @NotEmpty
        @Valid
        List<Point> drawing_path // 사인 경로
) {
}
