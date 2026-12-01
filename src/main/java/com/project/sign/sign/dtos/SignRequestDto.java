package com.project.sign.sign.dtos;

/**
 *  - 닉네임
 *  - 받고 싶은 메시지
 *  - 크리에이터에게 하고 싶은 메시지
 */
public record SignRequestDto(
        String nickname,
        String cheerLetter,
        String fanLetter
        ) {
}
