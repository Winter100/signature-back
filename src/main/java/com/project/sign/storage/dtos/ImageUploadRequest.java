package com.project.sign.storage.dtos;

import com.project.sign.storage.entities.ImagePurpose;
import com.project.sign.storage.service.ImageUploadService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ImageUploadRequest(
        @NotNull ImagePurpose purpose,
        @NotBlank String contentType,
        @NotNull @Positive @Max(ImageUploadService.MAX_BYTES) Long contentLength
) {}
