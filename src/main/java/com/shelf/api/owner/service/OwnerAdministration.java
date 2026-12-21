package com.shelf.api.owner.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.api.OwnerListingOperations;
import com.shelf.api.owner.api.OwnerRecords.ListingRow;
import com.shelf.api.owner.api.OwnerRecords.MemberRow;
import com.shelf.api.owner.api.OwnerRecords.Page;
import com.shelf.api.owner.repository.OwnerRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.Principal;
import java.util.Locale;
import java.util.UUID;

@Service
public class OwnerAdministration {
    private final Accounts accounts;
    private final OwnerRepository owner;
    private final OwnerListingOperations listings;
    private final UUID ownerId;
    private final String ownerEmail;

    OwnerAdministration(Accounts accounts, OwnerRepository owner, OwnerListingOperations listings,
                        @Value("${SHELF_OWNER_MEMBER_ID:}") String configuredOwner,
                        @Value("${SHELF_OWNER_EMAIL:}") String configuredEmail) {
        this.accounts = accounts;
        this.owner = owner;
        this.listings = listings;
        this.ownerId = configuredOwner.isBlank() ? null : UUID.fromString(configuredOwner.strip());
        this.ownerEmail = configuredEmail.strip();
    }

    public boolean allowed(Principal principal) {
        if (ownerId == null || ownerEmail.isBlank() || principal == null) return false;
        try {
            // Match both identifiers on the verified principal, never on client inputs.
            var member = accounts.verified(principal);
            return ownerId.equals(member.id()) && ownerEmail.equalsIgnoreCase(member.email());
        } catch (DomainException denied) {
            return false;
        }
    }

    private UUID requireOwner(Principal principal) {
        if (!allowed(principal)) throw DomainException.missing("Not found.");
        return ownerId;
    }

    public Page<MemberRow> members(Principal principal, String query, int page) {
        requireOwner(principal);
        return owner.members(term(query), offset(page));
    }

    public Page<ListingRow> listings(Principal principal, String query, UUID member, int page) {
        requireOwner(principal);
        return owner.listings(term(query), member, offset(page));
    }

    @Transactional
    public void editMember(Principal principal, UUID id, String rawName, String rawUsername) {
        var actor = requireOwner(principal);
        var name = rawName.strip();
        var username = rawUsername.strip().toLowerCase(Locale.ROOT);
        if (name.isBlank() || name.chars().anyMatch(Character::isISOControl)
                || !username.matches("[a-z0-9_]{2,48}")) {
            throw DomainException.badRequest("Enter a name and a handle with 2–48 letters, digits or underscores.");
        }
        try {
            if (!owner.editMember(id, name, username)) throw DomainException.missing("Active member not found.");
        } catch (DuplicateKeyException ex) {
            throw DomainException.conflict("That handle is already taken.");
        }
        owner.audit(actor, "EDIT_MEMBER", id, 0);
    }

    @Transactional
    public void removeMember(Principal principal, UUID id) {
        var actor = requireOwner(principal);
        if (actor.equals(id)) throw DomainException.conflict("The owner account cannot be removed from this panel.");
        if (!owner.disable(id)) {
            if (owner.disabled(id)) return;
            throw DomainException.missing("Member not found.");
        }
        owner.scrubPrivateProfile(id);
        var ids = owner.activeListingIds(id);
        for (var listingId : ids) listings.archiveForOwner(listingId);
        owner.audit(actor, "REMOVE_MEMBER", id, ids.size());
    }

    @Transactional
    public void editListing(Principal principal, UUID id, String title, String description) {
        var actor = requireOwner(principal);
        if (title.strip().isBlank() || title.chars().anyMatch(Character::isISOControl)) {
            throw DomainException.badRequest("Enter a listing title.");
        }
        listings.editTextForOwner(id, title.strip(), description.strip());
        owner.audit(actor, "EDIT_LISTING", id, 1);
    }

    @Transactional
    public void removeListing(Principal principal, UUID id) {
        var actor = requireOwner(principal);
        if (listings.archiveForOwner(id)) owner.audit(actor, "REMOVE_LISTING", id, 1);
    }

    private static String term(String input) {
        if (input.length() > 254) throw DomainException.badRequest("Search is too long.");
        return input.strip().toLowerCase(Locale.ROOT).replaceFirst("^@", "");
    }

    private static long offset(int page) {
        if (page < 0 || page > 10_000) throw DomainException.badRequest("Invalid page.");
        return (long) page * Page.size();
    }
}
