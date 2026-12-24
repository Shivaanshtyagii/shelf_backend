package com.shelf.api.listings.web;

import com.shelf.api.assets.api.DocumentView;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.MarketplaceItem;
import com.shelf.api.listings.api.LibraryCounts;
import com.shelf.api.listings.api.ListingPageResponse;
import com.shelf.api.listings.api.ListingResponse;
import com.shelf.api.listings.domain.ListingDraft;
import com.shelf.api.common.moderation.ClientModerationSignal;
import com.shelf.api.listings.domain.ListingSearch;
import com.shelf.api.listings.service.ListingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class MarketplaceController {
    private final ListingService marketplace;

    MarketplaceController(ListingService marketplace) {
        this.marketplace = marketplace;
    }

    @GetMapping("/explore")
    ListingPageResponse explore(Principal principal, @RequestParam(defaultValue = "") @Size(max = 120) String q,
                             @RequestParam(defaultValue = "") @Size(max = 80) String subject,
                             @RequestParam(defaultValue = "") @Size(max = 100) String exam,
                             @RequestParam(defaultValue = "") @Size(max = 100) String topic,
                             @RequestParam(defaultValue = "") @Pattern(regexp = "|JEE|NEET|CAT|GATE|UPSC|SSC") String examGroup,
                             @RequestParam(defaultValue = "RELEVANCE") ListingSearch.Sort sort,
                             @RequestParam(defaultValue = "0") @Min(0) @Max(100000000) int page,
                             @RequestParam(defaultValue = "12") @Min(1) @Max(40) int size) {
        return marketplace.explore(principal, new ListingSearch(q, subject, exam, topic, examGroup, sort, page, size, null, "", null, null));
    }

    @GetMapping("/campus")
    ListingPageResponse campus(Principal principal, @RequestParam Listing.Scope scope,
                             @RequestParam(required = false) UUID collegeId,
                             @RequestParam(defaultValue = "false") boolean allColleges,
                             @RequestParam(required = false) Listing.MaterialType materialType,
                             @RequestParam(required = false) @Size(max = 100) String category,
                             @RequestParam(required = false) @Size(max = 100) String subcategory,
                             @RequestParam(required = false) @Size(max = 100) String item,
                             @RequestParam(required = false) Listing.ItemCondition condition,
                             @RequestParam(required = false) Listing.SaleType saleType,
                             @RequestParam(required = false) @Min(0) @Max(10_000_000) Integer minPrice,
                             @RequestParam(required = false) @Min(0) @Max(10_000_000) Integer maxPrice,
                             @RequestParam(defaultValue = "") @Size(max = 160) String branch,
                             @RequestParam(required = false) @Min(1) @Max(99) Integer semester,
                             @RequestParam(defaultValue = "") @Size(max = 120) String q,
                             @RequestParam(defaultValue = "") @Size(max = 80) String subject,
                             @RequestParam(defaultValue = "NEWEST") ListingSearch.Sort sort,
                             @RequestParam(defaultValue = "0") @Min(0) @Max(100000000) int page,
                             @RequestParam(defaultValue = "12") @Min(1) @Max(40) int size) {
        var filters = scope == Listing.Scope.CAMPUS_MARKETPLACE
                ? new ListingSearch.MarketplaceFilters(category, subcategory, item, condition, saleType, minPrice, maxPrice)
                : null;
        return marketplace.campus(scope, principal, collegeId, allColleges, new ListingSearch(q, subject, "", "", "", sort, page, size, materialType, branch, semester, filters));
    }

    @GetMapping("/marketplace/catalog")
    List<MarketplaceItem> marketplaceCatalog() {
        return marketplace.marketplaceCatalog();
    }

    @GetMapping("/published/{id}/file")
    ResponseEntity<Void> publicFile(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean preview,
                                    @RequestParam(defaultValue = "false") boolean download,
                                    @RequestParam(defaultValue = "0") @Min(0) @Max(11) int photo) {
        return ResponseEntity.status(302).location(marketplace.publicFile(id, preview, photo, download)).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/explore/{id}/preview")
    ResponseEntity<Void> explorePreview(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean cover) {
        return ResponseEntity.status(302).location(marketplace.explorePreview(id, cover)).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/campus/{id}/preview")
    ResponseEntity<Void> campusPreview(Principal principal, @PathVariable UUID id,
                                       @RequestParam(defaultValue = "false") boolean cover) {
        return ResponseEntity.status(302).location(marketplace.campusPreview(id, principal, cover))
                .cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/listings/mine")
    List<ListingResponse> mine(Principal principal) {
        return marketplace.mine(principal).stream().map(ListingResponse::from).toList();
    }

    @GetMapping("/listings/mine/counts")
    LibraryCounts counts(Principal principal) {
        return marketplace.counts(principal);
    }

    @GetMapping(value = "/listings/mine", params = "drafts")
    List<ListingResponse> minePage(Principal principal, @RequestParam boolean drafts,
                                   @RequestParam(defaultValue = "") @Size(max = 120) String title,
                                   @RequestParam(required = false) Listing.Scope scope,
                                   @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page) {
        return marketplace.minePage(principal, drafts, page, title, scope);
    }

    @GetMapping("/listings/{id}")
    ListingResponse owned(Principal principal, @PathVariable UUID id) {
        return ListingResponse.from(marketplace.myListing(id, principal));
    }

    record UploadText(@NotBlank @Size(max=120) String title, @NotNull @Size(max=2000) String description) {}

    @PostMapping("/listings/check-text")
    ResponseEntity<Void> checkText(Principal principal, @Valid @RequestBody UploadText input) {
        marketplace.validateUploadText(principal, input.title(), input.description());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/listings")
    ListingResponse draft(Principal principal, @Valid @RequestBody ListingDraftRequest input) {
        var draft = input.toDraft();
        marketplace.validateListingText(principal, null, draft);
        return ListingResponse.from(marketplace.save(principal, null, draft));
    }

    @PutMapping("/listings/{id}")
    ListingResponse edit(Principal principal, @PathVariable UUID id, @Valid @RequestBody ListingDraftRequest input) {
        var draft = input.toDraft();
        marketplace.validateListingText(principal, id, draft);
        return ListingResponse.from(marketplace.save(principal, id, draft));
    }

    @PostMapping("/listings/{id}/publish")
    ListingResponse publish(Principal principal, @PathVariable UUID id, @Valid @RequestBody RevisionRequest input) {
        marketplace.validateExistingListingText(principal, id, input.revision());
        return ListingResponse.from(marketplace.publishDraft(id, principal, input.revision()));
    }

    @PostMapping("/listings/{id}/submit")
    ListingResponse submit(Principal principal, @PathVariable UUID id, @Valid @RequestBody RevisionRequest input) {
        marketplace.validateExistingListingText(principal, id, input.revision());
        return ListingResponse.from(marketplace.submit(id, principal, input.revision()));
    }

    @PostMapping("/listings/{id}/archive")
    ListingResponse archive(Principal principal, @PathVariable UUID id) {
        return ListingResponse.from(marketplace.archive(id, principal));
    }

    @DeleteMapping("/listings/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void delete(Principal principal, @PathVariable UUID id) {
        marketplace.delete(id, principal);
    }

    @GetMapping("/documents/{id}")
    ResponseEntity<DocumentView> document(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(marketplace.document(id, principal));
    }

    @GetMapping("/listings/{id}/attachment")
    ResponseEntity<Void> attachment(Principal principal, @PathVariable UUID id,
                                    @RequestParam(defaultValue = "0") @Min(0) @Max(11) int photo,
                                    @RequestParam(defaultValue = "false") boolean inline) {
        var link = marketplace.attachment(id, principal, photo, inline);
        return ResponseEntity.status(302).location(link).cacheControl(CacheControl.noStore()).build();
    }

    record ListingDraftRequest(@NotNull Listing.Scope scope, @NotBlank @Size(max = 120) String title,
                 @NotBlank @Size(max = 2000) String description, @Size(max = 80) String subject,
                 @Min(0) @Max(10_000_000) Integer priceMinor, UUID assetId, @Min(0) int revision,
                 @Size(max = 240) String pickupLocation, @Size(max = 512) String pickupPlaceId, @Size(max = 11) List<@NotNull UUID> extraPhotoIds, Boolean publish, Listing.MaterialType materialType, @Min(1) @Max(99) Integer semester, Listing.ItemCondition itemCondition,
                 @Size(max = 160) String branch, @Size(max = 80) String customMaterialType,
                 @Size(max = 240) String marketplaceItemCode, @Size(max = 100) String brandModel, Listing.SaleType saleType,
                 @Size(max = 100) String examName, @Size(min = 1, max = 10) List<@NotBlank @Size(max = 100) String> topics,
                 @Size(max=12) List<@Valid @NotNull ClientModerationSignal> clientModerationSignals) {
        ListingDraft toDraft() {
            return new ListingDraft(scope, title, description, subject, priceMinor == null ? 0 : priceMinor,
                    assetId, revision, pickupLocation, pickupPlaceId, extraPhotoIds, Boolean.TRUE.equals(publish), materialType, semester, itemCondition, branch, customMaterialType, marketplaceItemCode, brandModel, saleType, examName, topics, clientModerationSignals);
        }
    }
    record RevisionRequest(@Min(1) int revision) {}
}
