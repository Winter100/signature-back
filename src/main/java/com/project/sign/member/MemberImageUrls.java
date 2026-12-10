package com.project.sign.member;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.UUID;

@Component
public final class MemberImageUrls {
    public static final String PROFILE_PATH = "/api/v1/member/profile-images";
    public static final String PROFILE_OBJECT_PREFIX = "members/profile/";
    public static final String PLATFORM_PATH = "/api/v1/member/platform-images";
    public static final String PLATFORM_OBJECT_PREFIX = "platforms/marks/";

    private final String profileUrlPrefix;
    private final String platformUrlPrefix;

    public MemberImageUrls(@Value("${STORAGE_R2_PUBLIC_BASE_URL:}") String publicBaseUrl) {
        String base = publicBaseUrl.strip();
        if (base.isEmpty()) {
            profileUrlPrefix = PROFILE_PATH + "/";
            platformUrlPrefix = PLATFORM_PATH + "/";
            return;
        }

        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException exception) {
            throw invalidPublicBaseUrl();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw invalidPublicBaseUrl();
        }
        profileUrlPrefix = base.replaceFirst("/+$", "") + "/" + PROFILE_OBJECT_PREFIX;
        platformUrlPrefix = base.replaceFirst("/+$", "") + "/" + PLATFORM_OBJECT_PREFIX;
    }

    public String profile(UUID key) {
        return key == null ? null : profileUrlPrefix + key;
    }

    public String platform(UUID key) {
        return key == null ? null : platformUrlPrefix + key;
    }

    private static IllegalArgumentException invalidPublicBaseUrl() {
        return new IllegalArgumentException("STORAGE_R2_PUBLIC_BASE_URL must be an absolute HTTPS URL without credentials, query, or fragment");
    }
}
