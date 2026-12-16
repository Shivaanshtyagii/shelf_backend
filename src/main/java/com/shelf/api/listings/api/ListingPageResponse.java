package com.shelf.api.listings.api;

import com.shelf.api.listings.api.Listing.Scope;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ListingPageResponse(List<Card> items, int page, boolean hasNext, long totalPages, MaterialFilters filters) {
    public record MaterialFilters(List<String> branches, List<Integer> semesters) {}

    public record Card(UUID id, Scope scope, String title, String description, String subject,
                       int priceMinor, OffsetDateTime publishedAt, String pickupLocation, String pickupPlaceId, int extraPhotoCount, Listing.MaterialType materialType, Integer semester, Listing.ItemCondition itemCondition, UUID ownerId, String branch, String customMaterialType, String marketplaceItemCode, String brandModel, Listing.SaleType saleType) {
        public static Card from(Listing row) {
            return new Card(row.id(), row.scope(), row.title(), row.description(), row.subject(), row.priceMinor(),
                row.publishedAt(), row.pickupLocation(), row.pickupPlaceId(), row.extraPhotoCount(), row.materialType(), row.semester(), row.itemCondition(), row.ownerId(), row.branch(), row.customMaterialType(), row.marketplaceItemCode(), row.brandModel(), row.saleType());
        }
    }
}
