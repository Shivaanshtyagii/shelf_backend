package com.shelf.api.accounts.api;

import com.shelf.api.common.error.DomainException;

import java.util.Optional;
import java.util.UUID;

public interface ProfileCampuses {
    Optional<UUID> campusOf(UUID memberId);

    UUID verifiedCampus(UUID memberId);

    default UUID requireCampus(UUID memberId) {
        return campusOf(memberId).orElseThrow(() ->
                DomainException.conflict("Choose your college to see campus listings."));
    }
}
