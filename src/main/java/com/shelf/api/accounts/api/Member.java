package com.shelf.api.accounts.api;

import java.util.UUID;

public record Member(UUID id, String email, String displayName, boolean verified, String role, UUID photoAssetId) {
    public boolean moderator() { return "MODERATOR".equals(role); }
}
