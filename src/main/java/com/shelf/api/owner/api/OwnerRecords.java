package com.shelf.api.owner.api;

import java.util.List;
import java.util.UUID;

public final class OwnerRecords {
    private OwnerRecords() {}

    public record MemberRow(UUID id, String username, String displayName, String email, boolean disabled) {}
    public record ListingRow(UUID id, UUID ownerId, String title, String description, String status, String scope) {}
    public record Page<T>(List<T> items, boolean hasMore) {
        private static final int SIZE = 25;
        public static int size() { return SIZE; }
        public static <T> Page<T> of(List<T> rows) {
            return new Page<>(List.copyOf(rows.subList(0, Math.min(SIZE, rows.size()))), rows.size() > SIZE);
        }
    }
}
