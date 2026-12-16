package com.shelf.api.listings.domain;

import com.shelf.api.listings.api.Listing.MaterialType;

public record ListingSearch(String q, String subject, Sort sort, int page, int size, MaterialType materialType, String branch, Integer semester) {
    public enum Sort { RELEVANCE, NEWEST, PRICE_LOW, PRICE_HIGH }
}
