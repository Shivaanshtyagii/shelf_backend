package com.shelf.api.listings.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.api.Assets;
import com.shelf.community.Ratings;
import com.shelf.api.accounts.api.ProfileCampuses;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.ListingResponse;
import com.shelf.api.listings.repository.NoteCommunityRepository;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.security.Principal;
import java.util.*;

@Service
public class NoteCommunityService {
    private final NoteCommunityRepository repository;
    private final Accounts accounts;
    private final ListingService listings;
    private final Ratings ratings;
    private final Assets assets;
    private final ProfileCampuses campuses;

    public NoteCommunityService(NoteCommunityRepository repository, Accounts accounts, ListingService listings, Assets assets, ProfileCampuses campuses, Ratings ratings) {
        this.ratings = ratings;
        this.campuses = campuses;
        this.assets = assets;
        this.repository = repository;
        this.accounts = accounts;
        this.listings = listings;
    }

    Listing note(UUID id, Principal principal) {
        var row = listings.visible(id, principal == null ? null : accounts.current(principal));
        if (row.scope() == Listing.Scope.CAMPUS_MARKETPLACE) throw DomainException.missing("Note unavailable.");
        return row;
    }

    public Map<String,Object> detail(UUID id, Principal principal, boolean opened) {
        var row = note(id, principal);
        UUID viewer = principal == null ? null : accounts.current(principal).id();
        if (opened) repository.recordView(id);
        var author = repository.author(row.ownerId(), id, viewer);
        addPhoto(author);
        var file = repository.file(row.assetId());
        var related = repository.related(row);
        var summary = ratings.summary("listing",id,viewer);
        author.putAll(ratings.authorSummary(row.ownerId()));
        return Map.of("myReview", summary.myReview(), "file",file,"activity",repository.activity(id, viewer),"note",ListingResponse.from(row),"author",author,"owned",row.ownerId().equals(viewer),
            "signedIn",viewer!=null,"related",related,
            "distribution",summary.distribution(),"reviews",summary.reviews());
    }

    public Map<String,Object> publicProfile(String identifier, Principal principal) {
        UUID id;
        try { id = UUID.fromString(identifier); }
        catch (IllegalArgumentException notId) {
            id = repository.memberByUsername(identifier).orElseThrow(() -> DomainException.missing("Member profile unavailable."));
        }
        UUID viewer = principal == null ? null : accounts.current(principal).id();
        var profile = repository.publicProfile(id, viewer).orElseThrow(() -> DomainException.missing("Member profile unavailable."));
        profile.put("id", id);
        addPhoto(profile);
        profile.put("notes", repository.publicNotes(id, viewer));
        UUID campus = viewer == null ? null : campuses.campusOf(viewer).orElse(null);
        profile.put("marketplace", campus == null ? List.of() : repository.marketplace(id, campus));
        profile.put("ratings", ratings.summary("member", id, viewer));
        profile.put("signedIn", viewer != null);
        profile.put("canMessage", viewer != null && !viewer.equals(id));
        return profile;
    }

    private UUID otherMember(UUID id, Principal principal) {
        UUID viewer = accounts.current(principal).id();
        if (viewer.equals(id)) throw DomainException.badRequest("Choose another member.");
        if (repository.publicProfile(id, viewer).isEmpty()) throw DomainException.missing("Member profile unavailable.");
        return viewer;
    }

    public void followMember(UUID id, Principal principal, boolean enabled) {
        repository.follow(otherMember(id, principal), id, enabled);
    }

    public void rateMember(UUID id, Principal principal, Ratings.Review review) {
        ratings.submit("member", id, otherMember(id, principal), review);
    }

    private void addPhoto(Map<String,Object> profile) {
        var photo = (UUID) profile.remove("photo_asset_id");
        if (photo != null && assets.configured()) {
            try {
                profile.put("photo", assets.view(photo));
            } catch (DomainException unavailablePhoto) {
                // The author may have replaced their photo between the two reads.
            }
        }
    }

    public URI download(UUID id, Principal principal) {
        var row=note(id,principal);
        if (row.priceMinor() > 0 && (principal == null || !row.ownerId().equals(accounts.current(principal).id()))) {
            throw DomainException.forbidden("Only the preview is available for paid materials.");
        }
        var location=row.priceMinor()==0 ? listings.publicFile(id,false,0,true) : listings.attachment(id,principal,0,false);
        repository.recordDownload(id);
        return location;
    }

    public List<Map<String,Object>> saved(Principal principal, int offset) {
        if (offset < 0) throw DomainException.badRequest("Invalid page offset.");
        var member = accounts.current(principal);
        return repository.saved(member.id(), offset);
    }

    public void rate(UUID id, Principal p, Ratings.Review review) {
        var row=note(id,p);
        UUID viewer=accounts.current(p).id();
        if(viewer.equals(row.ownerId())) throw DomainException.badRequest("Choose a note by another author.");
        ratings.submit("listing",id,viewer,review);
    }

    public void follow(UUID id, Principal p,boolean enabled) {
        UUID author=note(id,p).ownerId(), viewer=accounts.current(p).id();
        if(author.equals(viewer)) throw DomainException.badRequest("You cannot follow yourself.");
        repository.follow(viewer, author, enabled);
    }
    @org.springframework.transaction.annotation.Transactional
    public long like(UUID id, Principal principal, boolean enabled) {
        note(id, principal);
        return repository.like(accounts.current(principal).id(), id, enabled);
    }

    public void bookmark(UUID id, Principal p,boolean enabled) {
        note(id,p);
        repository.bookmark(accounts.current(p).id(), id, enabled);
    }

}
