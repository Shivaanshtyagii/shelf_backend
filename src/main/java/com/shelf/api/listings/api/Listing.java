package com.shelf.api.listings.api;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Listing(UUID id, UUID ownerId, Scope scope, UUID institutionId, String title, String description,
                      String subject, int priceMinor, UUID assetId, Status status, int revision, OffsetDateTime publishedAt, String pickupLocation, String pickupPlaceId, int extraPhotoCount, MaterialType materialType, Integer semester, ItemCondition itemCondition, String branch, String customMaterialType, String marketplaceItemCode, String brandModel, SaleType saleType,
                      String examName, String[] topics) {
    public enum MaterialType { NOTES, PYQ, LAB_MANUAL, CHEATSHEET, HANDWRITTEN, MID_SEM, END_SEM, OTHER }
    public enum SaleType { FIXED_PRICE, NEGOTIABLE, GIVEAWAY }
    public enum ItemCondition { NEW, LIKE_NEW, GOOD, FAIR, NEEDS_REPAIR, FOR_PARTS }
    public enum Scope { EXPLORE, CAMPUS_MATERIALS, CAMPUS_MARKETPLACE }
    public enum Status { DRAFT, PENDING, APPROVED, REJECTED, ARCHIVED }
}
