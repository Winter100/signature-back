package com.project.sign.sign.dtos;

import jakarta.validation.constraints.Size;

/**
 *  - 닉네임
 *  - 받고 싶은 메시지
 *  - 크리에이터에게 하고 싶은 메시지
 */
public record SignRequestDto(
        @Size(max = 255) String nickname,
        @Size(max = 255) String signInscription,
        @Size(max = 200) String messageToCreator
        ) {
}
