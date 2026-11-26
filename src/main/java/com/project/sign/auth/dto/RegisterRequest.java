package com.project.sign.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(@NotBlank @Email @Size(max = 254) String email,
                              @NotBlank @BcryptPasswordLength String password,
                              @NotBlank @Size(max = 255) String nickname) {
}
