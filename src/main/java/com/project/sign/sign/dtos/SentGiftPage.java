package com.project.sign.sign.dtos;

import java.time.Instant;
import java.util.List;

public record SentGiftPage(List<Summary> items, long totalCount, int page, int size, int totalPages) {
    public record Summary(Long id, String fanNickname, String recipientNickname, Instant giftedAt, boolean deleted) {
    }

    public record Detail(String message, boolean hasImage, boolean deleted) {
    }
}
