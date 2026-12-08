package com.project.sign.member.dtos;

import java.util.List;

public record CreatorPlatformResponse(Long id, String value) {
    public record Selection(List<Long> lists) {
    }
}
