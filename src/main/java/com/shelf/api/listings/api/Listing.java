package com.shelf.api.listings.api;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Listing(UUID id, UUID ownerId, Scope scope, UUID institutionId, String title, String description,
                      String subject, int priceMinor, UUID assetId, Status status, int revision, OffsetDateTime publishedAt, String pickupLocation, String pickupPlaceId, int extraPhotoCount) {
    public enum Scope { EXPLORE, CAMPUS_MATERIALS, CAMPUS_MARKETPLACE }
    public enum Status { DRAFT, PENDING, APPROVED, REJECTED, ARCHIVED }
}
