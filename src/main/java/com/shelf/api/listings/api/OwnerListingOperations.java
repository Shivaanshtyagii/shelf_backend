package com.shelf.api.listings.api;

import java.util.UUID;

/** Owner-authorized commands; caller is responsible for authenticating the owner. */
public interface OwnerListingOperations {
    void editTextForOwner(UUID id, String title, String description);
    boolean archiveForOwner(UUID id);
}
