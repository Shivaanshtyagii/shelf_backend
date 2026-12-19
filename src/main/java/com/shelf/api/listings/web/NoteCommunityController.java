package com.shelf.api.listings.web;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.api.Assets;
import com.shelf.community.Ratings;
import com.shelf.api.accounts.api.ProfileCampuses;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.ListingResponse;
import com.shelf.api.listings.service.ListingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping("/api")
class NoteCommunityController {
    private final JdbcTemplate db;
    private final Accounts accounts;
    private final ListingService listings;
    private final Ratings ratings;
    private final Assets assets;
    private final ProfileCampuses campuses;

    NoteCommunityController(JdbcTemplate db, Accounts accounts, ListingService listings, Assets assets, ProfileCampuses campuses, Ratings ratings) {
        this.ratings = ratings;
        this.campuses = campuses;
        this.assets = assets;
        this.db = db;
        this.accounts = accounts;
        this.listings = listings;
    }

    private Listing note(UUID id, Principal principal) {
        var row = listings.visible(id, principal == null ? null : accounts.current(principal));
        if (row.scope() == Listing.Scope.CAMPUS_MARKETPLACE) throw DomainException.missing("Note unavailable.");
        return row;
    }

    @GetMapping("/notes/{id}")
    Map<String,Object> detail(@PathVariable UUID id, Principal principal, @RequestParam(defaultValue="false") boolean opened) {
        var row = note(id, principal);
        UUID viewer = principal == null ? null : accounts.current(principal).id();
        if (opened) db.update("insert into listings.note_activity(listing,views) values(?,1) on conflict(listing) do update set views=listings.note_activity.views+1",id);
        var author = db.queryForMap("""
            select display_name, created_at, verified, photo_asset_id,
              (select count(*) from listings.listing where owner_id=m.id and scope<>'CAMPUS_MARKETPLACE' and status='APPROVED') uploads,
              (select coalesce(sum(downloads),0) from listings.note_activity join listings.listing on listing=id where owner_id=m.id) downloads,
              (select count(*) from listings.follow where author=m.id) followers,
              exists(select 1 from listings.follow where author=m.id and follower=?) following,
              exists(select 1 from listings.bookmark where listing=? and member=?) saved
            from accounts.member m where m.id=?
            """, viewer,id,viewer,row.ownerId());
        var photo = (UUID) author.remove("photo_asset_id");
        if (photo != null && assets.configured()) {
            try {
                author.put("photo", assets.view(photo));
            } catch (DomainException unavailablePhoto) {
                // The author may have replaced their photo between the two reads.
            }
        }
        var file = db.queryForMap("""
            select max(f.byte_size) bytes, max(d.page_count) pages from assets.file f
            left join assets.document d on d.id=f.id where f.id=?
            """, row.assetId());
        var related = db.queryForList("""
            select id,title from listings.listing where owner_id=? and status='APPROVED' and scope=?
            and institution_id is not distinct from ? and id<>? order by published_at desc limit 6
            """,row.ownerId(),row.scope().name(),row.institutionId(),id);
        var summary = ratings.summary("listing",id,viewer);
        author.putAll(ratings.authorSummary(row.ownerId()));
        return Map.of("myReview", summary.myReview(), "file",file,"activity",db.queryForMap("select coalesce(max(views),0) views,coalesce(max(downloads),0) downloads from listings.note_activity where listing=?",id),"note",ListingResponse.from(row),"author",author,"owned",row.ownerId().equals(viewer),
            "signedIn",viewer!=null,"related",related,
            "distribution",summary.distribution(),"reviews",summary.reviews());
    }

    @GetMapping("/notes/{id}/download")
    org.springframework.http.ResponseEntity<Void> download(@PathVariable UUID id, Principal principal) {
        var row=note(id,principal);
        if (row.priceMinor() > 0 && (principal == null || !row.ownerId().equals(accounts.current(principal).id()))) {
            throw DomainException.forbidden("Only the preview is available for paid materials.");
        }
        var location=row.priceMinor()==0 ? listings.publicFile(id,false,0,true) : listings.attachment(id,principal,0,false);
        db.update("insert into listings.note_activity(listing,downloads) values(?,1) on conflict(listing) do update set downloads=listings.note_activity.downloads+1",id);
        return org.springframework.http.ResponseEntity.status(302).location(location).cacheControl(org.springframework.http.CacheControl.noStore()).build();
    }

    @GetMapping("/saved-notes")
    List<Map<String,Object>> saved(Principal principal, @RequestParam(defaultValue="0") int offset) {
        if (offset < 0) throw DomainException.badRequest("Invalid page offset.");
        var member = accounts.current(principal);
        return db.queryForList("""
            select l.id, l.title from listings.bookmark b join listings.listing l on l.id=b.listing
            where b.member=? and l.status='APPROVED' and
              (l.scope='EXPLORE' or (l.scope='CAMPUS_MATERIALS' and l.institution_id=?))
            order by b.created_at desc, l.id limit 50 offset ?
            """, member.id(), campuses.campusOf(member.id()).orElse(null), offset);
    }

    record Rating(@Min(1) @Max(5) int stars,@NotNull @Size(max=1200) String body) {}
    @PutMapping("/notes/{id}/rating")
    void rate(@PathVariable UUID id, Principal p,@Valid @RequestBody Rating rating) {
        var row=note(id,p);
        UUID viewer=accounts.current(p).id();
        if(viewer.equals(row.ownerId())) throw DomainException.badRequest("Choose a note by another author.");
        ratings.submit("listing",id,viewer,new Ratings.Review(rating.stars(),rating.body()));
    }

    @PutMapping("/notes/{id}/follow")
    void follow(@PathVariable UUID id, Principal p,@RequestParam boolean enabled) {
        UUID author=note(id,p).ownerId(), viewer=accounts.current(p).id();
        if(author.equals(viewer)) throw DomainException.badRequest("You cannot follow yourself.");
        db.update(enabled ? "insert into listings.follow values(?,?) on conflict do nothing" :
            "delete from listings.follow where follower=? and author=?",viewer,author);
    }
    @PutMapping("/notes/{id}/bookmark")
    void bookmark(@PathVariable UUID id, Principal p,@RequestParam boolean enabled) {
        note(id,p);
        db.update(enabled ? "insert into listings.bookmark(member,listing) values(?,?) on conflict do nothing" :
            "delete from listings.bookmark where member=? and listing=?",accounts.current(p).id(),id);
    }

}
