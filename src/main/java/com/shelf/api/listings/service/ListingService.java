package com.shelf.api.listings.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.accounts.api.Member;
import com.shelf.api.assets.api.Assets;
import com.shelf.api.assets.api.Documents;
import com.shelf.api.assets.api.DocumentView;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.accounts.api.ProfileCampuses;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.ListingResponse;
import com.shelf.api.listings.api.MarketplaceItem;
import com.shelf.api.listings.api.LibraryCounts;
import com.shelf.api.listings.api.ListingAccess;
import com.shelf.api.listings.api.ListingPageResponse;
import com.shelf.api.listings.domain.ListingDraft;
import com.shelf.api.listings.domain.ListingSearch;
import com.shelf.api.listings.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.shelf.api.listings.api.Listing.Scope;
import static com.shelf.api.listings.api.Listing.Status;

@Service
public class ListingService implements ListingAccess {
    private final ListingRepository listings;
    private final ProfileCampuses campuses;
    private final Assets assets;
    private final Documents documents;
    private final Accounts accounts;
    private final ContentModeration contentModeration;
    private final tools.jackson.databind.json.JsonMapper json;
    @org.springframework.beans.factory.annotation.Value("${shelf.content-moderation.enabled:true}")
    private boolean moderationEnabled;

    ListingService(Accounts accounts, ListingRepository listings, ProfileCampuses campuses, Assets assets, Documents documents, ContentModeration contentModeration, tools.jackson.databind.json.JsonMapper json) {
        this.accounts = accounts;
        this.contentModeration = contentModeration;
        this.json = json;
        this.listings = listings;
        this.campuses = campuses;
        this.assets = assets;
        this.documents = documents;
    }

    public ListingPageResponse campus(Scope scope, Principal principal, UUID collegeId, boolean allColleges, ListingSearch query) {
        if (scope == Scope.EXPLORE) throw DomainException.badRequest("Choose a campus category.");
        if (scope == Scope.CAMPUS_MARKETPLACE && principal == null) {
            throw DomainException.forbidden("Sign in and select your college to browse Campus Marketplace.");
        }
        var filters = query.marketplace();
        if (filters != null && filters.minPrice() != null && filters.maxPrice() != null
                && filters.minPrice() > filters.maxPrice()) {
            throw DomainException.badRequest("Minimum price must be less than or equal to maximum price.");
        }
        if (scope == Scope.CAMPUS_MARKETPLACE) {
            return discover(scope, campuses.requireCampus(accounts.current(principal).id()), query, List.of(), null);
        }
        var viewer = principal == null ? null : accounts.current(principal).id();
        var colleges = listings.materialColleges();
        UUID selected = collegeId;
        if (allColleges) {
            selected = null;
        } else if (selected == null && viewer != null) {
            selected = campuses.campusOf(viewer)
                    .filter(id -> colleges.stream().anyMatch(college -> college.id().equals(id)))
                    .orElse(null);
        }
        return discover(scope, selected, query, colleges, viewer);
    }

    public List<MarketplaceItem> marketplaceCatalog() {
        return listings.marketplaceCatalog();
    }

    public ListingPageResponse explore(Principal principal, ListingSearch query) {
        return discover(Scope.EXPLORE, null, query, List.of(), principal == null ? null : accounts.current(principal).id());
    }

    private ListingPageResponse discover(Scope scope, UUID institution, ListingSearch query,
                                         List<ListingPageResponse.College> colleges, UUID viewer) {
        var results = listings.discover(scope, institution, query);
        long total = listings.countDiscovery(scope, institution, query);
        var rows = results.stream().limit(query.size()).toList();
        var metrics = scope == Scope.CAMPUS_MARKETPLACE ? java.util.Map.<UUID, ListingPageResponse.Metrics>of()
                : listings.metrics(rows.stream().map(Listing::id).toList(), viewer);
        var cards = rows.stream().map(row -> ListingPageResponse.Card.from(row, metrics.get(row.id()))).toList();
        return new ListingPageResponse(cards, query.page(),
                (long) (query.page() + 1) * query.size() < total, Math.ceilDiv(total, query.size()), scope == Scope.CAMPUS_MATERIALS ? listings.materialFilters(institution, colleges) : null,
                scope == Scope.EXPLORE ? listings.exploreFilters(query.exam().strip(), query.subject().strip(), query.examGroup()) : null);
    }

    public LibraryCounts counts(Principal principal) {
        var owner = accounts.current(principal).id();
        return listings.counts(owner);
    }

    public List<ListingResponse> minePage(Principal principal, boolean drafts, int page, String title, Scope scope) {
        return listings.minePage(accounts.current(principal).id(), drafts, page, title, scope);
    }

    public List<Listing> mine(Principal principal) {
        var owner = accounts.current(principal).id();
        return listings.mine(owner);
    }

    public void validateUploadText(Principal principal, String title, String description) {
        accounts.current(principal);
        contentModeration.validateText(List.of(title, description), moderationEnabled);
    }

    public void validateListingText(Principal principal, UUID id, ListingDraft input) {
        var owner = accounts.current(principal).id();
        if (id != null) ownerListing(id, owner, false);
        contentModeration.validateText(ContentModeration.metadata(input), moderationEnabled);
    }

    public void validateExistingListingText(Principal principal, UUID id, int revision) {
        var owner = accounts.current(principal).id();
        var listing = ownerListing(id, owner, false);
        if (listing.status() != Status.DRAFT || listing.revision() != revision) {
            throw DomainException.conflict("Save the latest draft before publishing.");
        }
        contentModeration.validateText(ContentModeration.metadata(listing), moderationEnabled);
    }

    @Transactional
    public Listing save(Principal principal, UUID id, ListingDraft input) {
        var owner = accounts.current(principal).id();
        var previous = id == null ? null : ownerListing(id, owner, true);
        boolean published = previous != null && previous.status() == Status.APPROVED;
        if (published && (!input.publish() || previous.scope() != input.scope())) {
            throw DomainException.conflict("Published listings must stay in their original category.");
        }
        if (!published && previous != null && previous.status() != Status.DRAFT && previous.status() != Status.REJECTED) {
            throw DomainException.conflict("This listing is closed for editing.");
        }
        if (previous != null && previous.revision() != input.revision()) {
            throw DomainException.conflict("This draft has changed. Reload and try again.");
        }
        var college = input.scope() == Scope.EXPLORE ? null : campuses.verifiedCampus(owner);
        if (previous != null && previous.institutionId() != null && college != null && !previous.institutionId().equals(college)) {
            throw DomainException.conflict("Create a new listing for your verified college.");
        }
        boolean physical = input.scope() == Scope.CAMPUS_MARKETPLACE;
        if (!physical && input.materialType() == null) {
            throw DomainException.badRequest("Choose a material type.");
        }
        boolean explore = input.scope() == Scope.EXPLORE;
        if (explore && (input.materialType() == Listing.MaterialType.MID_SEM || input.materialType() == Listing.MaterialType.END_SEM)) {
            throw DomainException.badRequest("Semester papers belong in Campus Materials.");
        }
        String examName = explore && input.examName() != null ? input.examName().strip() : null;
        String[] topics = explore && input.topics() != null
                ? input.topics().stream().map(String::strip).distinct().toArray(String[]::new) : null;
        // A legacy edit must not erase the exam metadata assigned during backfill.
        if (explore && previous != null && examName == null && topics == null) {
            examName = previous.examName();
            topics = previous.topics();
        }
        if ((examName == null) != (topics == null) || (examName != null && examName.isBlank())) {
            throw DomainException.badRequest("Choose an exam and at least one topic.");
        }
        String subject = input.subject() == null ? "" : input.subject().strip();
        if (subject.isEmpty()) {
            if (!physical) throw DomainException.badRequest("Enter a subject for the notes.");
            subject = "Marketplace";
        }
        String location = physical && input.pickupLocation() != null ? input.pickupLocation().strip() : null;
        var oldPhotos = previous != null && previous.extraPhotoCount() > 0 ? listings.photos(id) : List.<UUID>of();
        var photos = input.extraPhotoIds();
        if (photos == null) {
            photos = physical && previous != null && Objects.equals(previous.assetId(), input.assetId()) ? oldPhotos : List.of();
        }
        if (!photos.isEmpty() && (!physical || input.assetId() == null || photos.contains(input.assetId())
                || photos.stream().distinct().count() != photos.size())) {
            throw DomainException.badRequest("Choose distinct product photos and a cover photo.");
        }
        var branch = input.scope() == Scope.CAMPUS_MATERIALS && input.branch() != null ? input.branch().strip() : null;
        requireCampusMaterial(input.scope(), branch, input.semester(), input.assetId());
        if (input.publish()) requirePublicationDetails(input.scope(), input.assetId(), location);

        String customMaterialType = null;
        if (input.materialType() == Listing.MaterialType.OTHER) {
            customMaterialType = input.customMaterialType() == null ? "" : input.customMaterialType().strip();
            if (physical || customMaterialType.isBlank()) throw DomainException.badRequest("Enter a custom material type.");
        }

        String itemCode = physical ? input.marketplaceItemCode() : null;
        if (itemCode != null && !listings.marketplaceItemExists(itemCode)) {
            throw DomainException.badRequest("Choose an item from the Marketplace catalog.");
        }
        String brandModel = physical && input.brandModel() != null ? input.brandModel().strip() : null;
        var saleType = physical ? input.saleType() : null;
        if (saleType != null && (saleType == Listing.SaleType.GIVEAWAY) != (input.priceMinor() == 0)) {
            throw DomainException.badRequest("Giveaways are free. Enter a positive price for items for sale.");
        }

        var previousAsset = previous == null ? null : previous.assetId();
        if (input.assetId() != null && Objects.equals(previousAsset, input.assetId())) {
            assets.requireClean(input.assetId(), owner, kind(input.scope()));
        } else {
            if (input.assetId() != null) assets.claim(input.assetId(), owner, kind(input.scope()));
            assets.release(previousAsset, owner);
        }
        for (var photo : oldPhotos) if (!photos.contains(photo)) assets.release(photo, owner);
        for (var photo : photos) if (!oldPhotos.contains(photo)) assets.claim(photo, owner, Assets.Kind.PHOTO);
        var listing = new Listing(id == null ? UUID.randomUUID() : id, owner, input.scope(), college,
                input.title().strip(), input.description().strip(), subject, input.priceMinor(),
                input.assetId(), Status.DRAFT, 1, null, location, physical && location != null && !location.isBlank() ? input.pickupPlaceId() : null, photos.size(), physical ? null : input.materialType(),
                input.scope() == Scope.CAMPUS_MATERIALS ? input.semester() : null, physical ? input.itemCondition() : null, branch, customMaterialType, itemCode, brandModel, saleType, examName, topics);
        if (previous == null) listings.insert(listing);
        else listings.replace(listing);
        if (!photos.equals(oldPhotos)) listings.replacePhotos(listing.id(), photos);
        if (previous != null && (!Objects.equals(previousAsset, input.assetId()) || !photos.equals(oldPhotos))) {
            contentModeration.attachmentsChanged(listing.id());
        }
        if (!input.publish() && moderationEnabled && input.clientModerationSignals() != null && !input.clientModerationSignals().isEmpty())
            contentModeration.rememberDraft(listing.id(), ownerListing(listing.id(), owner, false).revision(), json.writeValueAsString(input.clientModerationSignals()));
        if (input.publish() && moderationEnabled) return queueScan(listing.id(), accounts.current(principal), input.clientModerationSignals());
        if (input.publish() && !published) return listings.transition(listing.id(), Status.APPROVED);
        return ownerListing(listing.id(), owner, false);
    }

    @Transactional
    public Listing publishDraft(UUID id, Principal principal, int revision) {
        var owner = accounts.current(principal).id();
        var draft = ownerListing(id, owner, true);
        if (draft.status() != Status.DRAFT || draft.revision() != revision) {
            throw DomainException.conflict("This draft has changed. Refresh My Stuff before publishing.");
        }
        requireAffiliation(draft);
        requireCampusMaterial(draft.scope(), draft.branch(), draft.semester(), draft.assetId());
        requirePublicationDetails(draft.scope(), draft.assetId(), draft.pickupLocation());
        assets.requireClean(draft.assetId(), owner, kind(draft.scope()));
        return moderationEnabled ? queueScan(id, accounts.current(principal), null) : listings.transition(id, Status.APPROVED);
    }

    private Listing queueScan(UUID id, Member member, List<com.shelf.api.common.moderation.ClientModerationSignal> signals) {
        var pending = listings.transition(id, Status.PENDING);
        contentModeration.enqueue(id, pending.revision(), member.verified(), json.writeValueAsString(signals == null ? List.of() : signals));
        return pending;
    }

    private void requireCampusMaterial(Scope scope, String branch, Integer semester, UUID attachment) {
        if (scope != Scope.CAMPUS_MATERIALS) return;
        if (branch == null || branch.isBlank()) throw DomainException.badRequest("Enter a branch for the material.");
        if (semester == null) throw DomainException.badRequest("Choose a semester for the material.");
        if (attachment == null) throw DomainException.badRequest("Attach the notes as a PDF or images.");
    }

    private void requirePublicationDetails(Scope scope, UUID attachment, String location) {
        if (attachment == null) throw DomainException.badRequest("Add an attachment before publishing.");
        if (scope == Scope.CAMPUS_MARKETPLACE && (location == null || location.isBlank())) {
            throw DomainException.badRequest("Enter a pickup location.");
        }
    }

    @Transactional
    public Listing submit(UUID id, Principal principal, int revision) {
        var owner = accounts.current(principal).id();
        var listing = ownerListing(id, owner, true);
        if (listing.status() != Status.DRAFT || listing.revision() != revision) {
            throw DomainException.conflict("Save the latest draft before submitting.");
        }
        requireAffiliation(listing);
        requireCampusMaterial(listing.scope(), listing.branch(), listing.semester(), listing.assetId());
        assets.requireClean(listing.assetId(), owner, kind(listing.scope()));
        return moderationEnabled ? queueScan(id, accounts.current(principal), null) : listings.transition(id, Status.PENDING);
    }

    @Transactional
    public Listing archive(UUID id, Principal principal) {
        var owner = accounts.current(principal).id();
        var listing = ownerListing(id, owner, true);
        if (listing.status() == Status.ARCHIVED) return listing;
        var archived = listings.transition(id, Status.ARCHIVED);
        releaseAttachments(listing);
        return archived;
    }

    @Transactional
    public void delete(UUID id, Principal principal) {
        var owner = accounts.current(principal).id();
        var listing = ownerListing(id, owner, true);
        if (listing.status() != Status.ARCHIVED) releaseAttachments(listing);
        listings.delete(id, owner);
    }

    public Listing myListing(UUID id, Principal principal) {
        return owned(id, accounts.current(principal).id());
    }

    @Override
    public Listing owned(UUID id, UUID owner) { return ownerListing(id, owner, false); }

    @Override
    public Listing visible(UUID id, Member member) {
        var listing = listings.find(id, false).orElseThrow(() -> DomainException.missing("Listing unavailable."));
        requireVisible(listing, member);
        return listing;
    }

    private void requireVisible(Listing listing, Member member) {
        if (listing.status() != Status.APPROVED) throw DomainException.missing("Listing unavailable.");
        if (listing.scope() == Scope.CAMPUS_MARKETPLACE && (member == null || campuses.campusOf(member.id()).filter(listing.institutionId()::equals).isEmpty())) {
            throw DomainException.missing("Listing unavailable.");
        }
    }

    public URI attachment(UUID id, Principal principal, int photo, boolean inline) {
        var member = accounts.current(principal);
        var listing = listings.find(id, false).orElseThrow(() -> DomainException.missing("Listing unavailable."));
        authorizeAttachment(listing, member);
        if (photo > listing.extraPhotoCount()) throw DomainException.missing("Photo unavailable.");
        var asset = photo == 0 ? listing.assetId() : listings.photos(id).get(photo - 1);
        return inline ? assets.view(asset) : assets.download(asset);
    }

    public URI publicFile(UUID id, boolean sample, int photo, boolean download) {
        var listing = listings.find(id, false).filter(row -> row.status() == Status.APPROVED && row.assetId() != null)
                .orElseThrow(() -> DomainException.missing("Listing unavailable."));
        if (sample) return preview(listing, false);
        if (listing.scope() != Scope.CAMPUS_MARKETPLACE && listing.priceMinor() != 0)
            throw DomainException.forbidden("Only the preview is available for paid materials.");
        if (photo > listing.extraPhotoCount()) throw DomainException.missing("Photo unavailable.");
        var asset = photo == 0 ? listing.assetId() : listings.photos(id).get(photo - 1);
        return listing.scope() == Scope.CAMPUS_MARKETPLACE && !download ? assets.view(asset) : assets.download(asset);
    }

    public URI explorePreview(UUID id, boolean cover) {
        var listing = listings.find(id, false)
                .filter(row -> row.scope() == Scope.EXPLORE && row.status() == Status.APPROVED)
                .orElseThrow(() -> DomainException.missing("Preview unavailable."));
        return preview(listing, cover);
    }

    public URI campusPreview(UUID id, Principal principal, boolean cover) {
        var listing = visible(id, accounts.current(principal));
        if (listing.scope() != Scope.CAMPUS_MATERIALS) throw DomainException.missing("Preview unavailable.");
        return preview(listing, cover);
    }

    private URI preview(Listing listing, boolean cover) {
        if (listing.assetId() == null) throw DomainException.missing("Preview unavailable.");
        return documents.preview(listing.assetId(), listing.ownerId(), cover);
    }

    public DocumentView document(UUID id, Principal principal) {
        var member = accounts.current(principal);
        var listing = listings.withAttachment(id);
        var owner = member.id();
        if (listing.isPresent()) {
            authorizeAttachment(listing.get(), member);
            owner = listing.get().ownerId();
        }
        return documents.view(id, owner);
    }

    private void authorizeAttachment(Listing listing, Member member) {
        var reviewing = member.moderator() && listing.status() == Status.PENDING;
        if (!listing.ownerId().equals(member.id()) && !reviewing) {
            requireVisible(listing, member);
            if (listing.scope() != Scope.CAMPUS_MARKETPLACE && listing.priceMinor() > 0) {
                throw DomainException.forbidden("Only the five-page preview is available for paid materials.");
            }
        }
        if (listing.status() == Status.ARCHIVED || listing.assetId() == null) throw DomainException.missing("Attachment unavailable.");
    }

    @Override
    public List<Listing> queue() { return listings.queue(); }

    @Override
    @Transactional
    public Listing decide(UUID id, int revision, Status result) {
        var listing = listings.find(id, true).orElseThrow(() -> DomainException.missing("Listing unavailable."));
        if (listing.revision() != revision) throw DomainException.conflict("The listing revision has changed.");
        return applyDecision(listing, result);
    }

    @Override
    @Transactional
    public Listing takeDown(UUID id) {
        var listing = listings.find(id, true).orElseThrow(() -> DomainException.missing("Listing unavailable."));
        return applyDecision(listing, Status.ARCHIVED);
    }

    private Listing applyDecision(Listing listing, Status result) {
        switch (result) {
            case APPROVED, REJECTED -> {
                if (listing.status() != Status.PENDING) throw DomainException.conflict("The listing is no longer under review.");
                if (result == Status.APPROVED) {
                    requireAffiliation(listing);
                    requireCampusMaterial(listing.scope(), listing.branch(), listing.semester(), listing.assetId());
                    assets.requireClean(listing.assetId(), listing.ownerId(), kind(listing.scope()));
                }
            }
            case ARCHIVED -> {
                if (listing.status() != Status.APPROVED) throw DomainException.conflict("Only published listings can be taken down.");
            }
            default -> throw DomainException.badRequest("Choose a valid review outcome.");
        }
        var reviewed = listings.transition(listing.id(), result);
        contentModeration.manual(listing.id(), result == Status.ARCHIVED ? "REJECTED" : result.name());
        if (result == Status.ARCHIVED) releaseAttachments(listing);
        return reviewed;
    }

    private Listing ownerListing(UUID id, UUID owner, boolean lock) {
        return listings.find(id, lock).filter(row -> row.ownerId().equals(owner))
                .orElseThrow(() -> DomainException.missing("Listing unavailable."));
    }

    private void requireAffiliation(Listing listing) {
        if (listing.institutionId() != null && !listing.institutionId().equals(campuses.verifiedCampus(listing.ownerId()))) {
            throw DomainException.forbidden("The listing belongs to a different campus.");
        }
    }

    private void releaseAttachments(Listing listing) {
        assets.release(listing.assetId(), listing.ownerId());
        if (listing.extraPhotoCount() > 0) {
            for (var photo : listings.photos(listing.id())) assets.release(photo, listing.ownerId());
            listings.replacePhotos(listing.id(), List.of());
        }
    }

    private Assets.Kind kind(Scope scope) {
        return scope == Scope.CAMPUS_MARKETPLACE ? Assets.Kind.PHOTO : Assets.Kind.PDF;
    }
}
