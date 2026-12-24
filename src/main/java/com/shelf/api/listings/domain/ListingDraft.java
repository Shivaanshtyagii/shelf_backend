package com.shelf.api.listings.domain;

import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.Listing.MaterialType;
import com.shelf.api.listings.api.Listing.Scope;

import com.shelf.api.listings.api.Listing.ItemCondition;

import java.util.List;
import com.shelf.api.common.moderation.ClientModerationSignal;
import java.util.UUID;

public record ListingDraft(Scope scope, String title, String description, String subject, int priceMinor,
                           UUID assetId, int revision, String pickupLocation, String pickupPlaceId, List<UUID> extraPhotoIds, boolean publish, MaterialType materialType, Integer semester, ItemCondition itemCondition, String branch, String customMaterialType, String marketplaceItemCode, String brandModel, Listing.SaleType saleType,
                           String examName, List<String> topics, List<ClientModerationSignal> clientModerationSignals) {}
