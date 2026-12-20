package com.project.sign.sign.dtos;

import java.time.Instant;
import java.util.List;

public record SentRequestPage(List<Item> items, long totalCount, int page, int size, int totalPages) {
    public record Item(Long id, String creatorNickname, String nickname, String signInscription,
                       String messageToCreator, Instant createdAt) {
    }
}
