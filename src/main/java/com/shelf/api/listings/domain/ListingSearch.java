package com.shelf.api.listings.domain;

import com.shelf.api.listings.api.Listing.MaterialType;

public record ListingSearch(String q, String subject, Sort sort, int page, int size, MaterialType materialType) {
    public enum Sort { RELEVANCE, NEWEST, PRICE_LOW, PRICE_HIGH }
}
