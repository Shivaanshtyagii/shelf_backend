package com.shelf.api.listings.domain;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record Discussion(UUID viewerId, Map<UUID, Person> people, List<Comment> comments) {
    public record Person(UUID id, String username, String displayName, URI photo) {}
    public record Comment(UUID id, UUID materialId, UUID parentId, UUID authorId, String content,
                          String[] mentions, long likesCount, boolean isLikedByCurrentUser,
                          OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
}
