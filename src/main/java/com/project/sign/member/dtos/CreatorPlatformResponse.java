package com.project.sign.member.dtos;

import java.util.List;

public record CreatorPlatformResponse(Long id, String value, String imageUrl) {
    public record Selection(List<Long> lists) {
    }
}
