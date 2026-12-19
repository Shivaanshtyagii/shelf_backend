package com.shelf.api.listings.repository;

import com.shelf.community.MessageStore;
import com.shelf.community.Messaging;
import com.shelf.community.RatingStore;
import com.shelf.community.Ratings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class LocalCommunityStores {
    private final JdbcTemplate db;

    public LocalCommunityStores(JdbcTemplate db) {
        this.db = db;
    }

    public Messaging messaging() {
        return new MessageStore(db);
    }

    public Ratings ratings() {
        return new RatingStore(db);
    }
}
