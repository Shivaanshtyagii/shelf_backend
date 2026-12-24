package com.shelf.api.listings.api;

import com.shelf.api.listings.api.Listing.Scope;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ListingPageResponse(List<Card> items, int page, boolean hasNext, long totalPages, MaterialFilters filters,
                                  ExploreFilters exploreFilters) {
    public record ExploreFilters(List<String> exams, List<String> subjects, List<String> topics) {}
    public record College(UUID id, String name, String aliases) {}
    public record MaterialFilters(List<String> branches, List<Integer> semesters, List<College> colleges, UUID selectedCollegeId) {}

    public record Metrics(long likes, boolean liked, long downloads, Double rating, long reviews, Integer pages) {}

    public record Card(UUID id, Scope scope, String title, String description, String subject,
                       int priceMinor, OffsetDateTime publishedAt, String pickupLocation, String pickupPlaceId, int extraPhotoCount, Listing.MaterialType materialType, Integer semester, Listing.ItemCondition itemCondition, UUID ownerId, String branch, String customMaterialType, String marketplaceItemCode, String brandModel, Listing.SaleType saleType,
                      String examName, String[] topics, Metrics metrics) {
        public static Card from(Listing row, Metrics metrics) {
            return new Card(row.id(), row.scope(), row.title(), row.description(), row.subject(), row.priceMinor(),
                row.publishedAt(), row.pickupLocation(), row.pickupPlaceId(), row.extraPhotoCount(), row.materialType(), row.semester(), row.itemCondition(), row.ownerId(), row.branch(), row.customMaterialType(), row.marketplaceItemCode(), row.brandModel(), row.saleType(), row.examName(), row.topics(), metrics);
        }
    }
}
