package com.project.sign.member.dtos;

public final class AdminUser {
    private AdminUser() {}

    public enum DirectoryRole {
        USER, CREATOR
    }

    public record Statistics(long receivedGifts, long storedGifts, long sentRequests,
                             long completed, long rejected, long pending) {}

    public record Detail(AdminCreator.Profile profile, AdminCreator.Statistics creatorStatistics,
                         Statistics userStatistics) {}
}
