package com.shelf.api.listings.web;

import com.shelf.api.listings.service.NoteCommunityService;
import com.shelf.community.Ratings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class NoteCommunityController {
    private final NoteCommunityService notes;

    NoteCommunityController(NoteCommunityService notes) {
        this.notes = notes;
    }

    @GetMapping("/members/{id}")
    ResponseEntity<Map<String,Object>> member(@PathVariable String id, Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notes.publicProfile(id, principal));
    }

    @PutMapping("/members/{id}/follow")
    void followMember(@PathVariable UUID id, Principal principal, @RequestParam boolean enabled) {
        notes.followMember(id, principal, enabled);
    }

    @PutMapping("/members/{id}/rating")
    void rateMember(@PathVariable UUID id, Principal principal, @Valid @RequestBody Rating rating) {
        notes.rateMember(id, principal, new Ratings.Review(rating.stars(), rating.body()));
    }

    @GetMapping("/notes/{id}")
    Map<String, Object> detail(@PathVariable UUID id, Principal principal,
                               @RequestParam(defaultValue = "false") boolean opened) {
        return notes.detail(id, principal, opened);
    }

    @GetMapping("/notes/{id}/download")
    ResponseEntity<Void> download(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.status(302).location(notes.download(id, principal))
                .cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/saved-notes")
    List<Map<String, Object>> saved(Principal principal, @RequestParam(defaultValue = "0") int offset) {
        return notes.saved(principal, offset);
    }

    record Rating(@Min(1) @Max(5) int stars, @NotNull @Size(max = 1200) String body) {}

    @PutMapping("/notes/{id}/rating")
    void rate(@PathVariable UUID id, Principal principal, @Valid @RequestBody Rating rating) {
        notes.rate(id, principal, new Ratings.Review(rating.stars(), rating.body()));
    }

    @PutMapping("/notes/{id}/follow")
    void follow(@PathVariable UUID id, Principal principal, @RequestParam boolean enabled) {
        notes.follow(id, principal, enabled);
    }

    @PutMapping("/notes/{id}/like")
    Map<String, Long> like(@PathVariable UUID id, Principal principal, @RequestParam boolean enabled) {
        return Map.of("likes", notes.like(id, principal, enabled));
    }

    @PutMapping("/notes/{id}/bookmark")
    void bookmark(@PathVariable UUID id, Principal principal, @RequestParam boolean enabled) {
        notes.bookmark(id, principal, enabled);
    }
}
