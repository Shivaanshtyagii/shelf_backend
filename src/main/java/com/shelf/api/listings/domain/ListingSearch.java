package com.shelf.api.listings.domain;

import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.Listing.MaterialType;

public record ListingSearch(String q, String subject, String exam, String topic, String examGroup, Sort sort, int page, int size, MaterialType materialType, String branch, Integer semester, MarketplaceFilters marketplace) {
    public record MarketplaceFilters(String category, String subcategory, String item, Listing.ItemCondition condition,
                                     Listing.SaleType saleType, Integer minPrice, Integer maxPrice) {}
    public enum Sort { RELEVANCE, NEWEST, PRICE_LOW, PRICE_HIGH }
}
