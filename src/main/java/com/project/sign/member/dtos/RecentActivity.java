package com.project.sign.member.dtos;

import java.time.Instant;

public record RecentActivity(Type type, Long id, String counterpartName, Instant occurredAt) {
    public enum Type {
        REQUEST_SENT, SIGNATURE_RECEIVED, REQUEST_RECEIVED, GIFT_SENT,
        APPLICATION_SUBMITTED, APPLICATION_REJECTED, PROFILE_UPDATED,
        PERSONAL_SIGNATURE_SAVED, PERSONAL_SIGNATURE_SAVED_AS_REPRESENTATIVE,
        PERSONAL_SIGNATURE_UPDATED, PERSONAL_SIGNATURE_DELETED, REPRESENTATIVE_SIGNATURE_SET
    }

    public record Source(Long id, String counterpartName, Instant occurredAt) {
        public RecentActivity activity(Type type) {
            return new RecentActivity(type, id, counterpartName, occurredAt);
        }
    }
}
