package com.shelf.api.owner.web;

import com.shelf.api.owner.api.OwnerRecords.ListingRow;
import com.shelf.api.owner.api.OwnerRecords.MemberRow;
import com.shelf.api.owner.api.OwnerRecords.Page;
import com.shelf.api.owner.service.OwnerAdministration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/owner")
class OwnerController {
    private final OwnerAdministration owner;

    OwnerController(OwnerAdministration owner) { this.owner = owner; }

    @GetMapping("/access")
    Access access(Principal principal) { return new Access(owner.allowed(principal)); }

    @GetMapping("/users")
    Page<MemberRow> members(Principal principal, @RequestParam(defaultValue = "") String q,
                            @RequestParam(defaultValue = "0") int page) {
        return owner.members(principal, q, page);
    }

    @GetMapping("/listings")
    Page<ListingRow> listings(Principal principal, @RequestParam(defaultValue = "") String q,
                             @RequestParam(required = false) UUID ownerId,
                             @RequestParam(defaultValue = "0") int page) {
        return owner.listings(principal, q, ownerId, page);
    }

    @PatchMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void editMember(Principal principal, @PathVariable UUID id, @Valid @RequestBody MemberEdit edit) {
        owner.editMember(principal, id, edit.displayName(), edit.username());
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(Principal principal, @PathVariable UUID id) { owner.removeMember(principal, id); }

    @PatchMapping("/listings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void editListing(Principal principal, @PathVariable UUID id, @Valid @RequestBody ListingEdit edit) {
        owner.editListing(principal, id, edit.title(), edit.description());
    }

    @DeleteMapping("/listings/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeListing(Principal principal, @PathVariable UUID id) { owner.removeListing(principal, id); }

    record Access(boolean allowed) {}
    record MemberEdit(@NotBlank @Size(max = 80) String displayName, @NotBlank @Size(max = 48) String username) {}
    record ListingEdit(@NotBlank @Size(max = 120) String title, @NotNull @Size(max = 2000) String description) {}
}
