package com.project.sign.member.dtos;

import java.util.List;

public record RequestableCreatorPage(
        List<AllowSignCreatorResponse> items, long totalCount, int page, int size, int totalPages
) {}
