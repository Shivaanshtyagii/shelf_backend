package com.shelf.api.moderation.domain;

import com.shelf.api.listings.api.Listing;

import java.util.List;

public record ModerationQueue(List<Listing> listings, List<ModerationReport> reports,
                              List<ModerationAppeal> appeals, List<java.util.Map<String,Object>> contentChecks) {}
