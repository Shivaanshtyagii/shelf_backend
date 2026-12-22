package com.shelf.api.assets.web;

import com.shelf.api.assets.service.PhotoModeration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.security.Principal;
import java.util.*;

@RestController
@RequestMapping("/api/moderation/photos")
class PhotoModerationController {
    private final PhotoModeration photos;
    PhotoModerationController(PhotoModeration photos) { this.photos=photos; }

    @GetMapping
    List<Map<String,Object>> queue(Principal principal) { return photos.queue(principal); }

    @GetMapping("/{id}/preview")
    ResponseEntity<Void> preview(Principal principal,@PathVariable UUID id) {
        return ResponseEntity.status(302).cacheControl(CacheControl.noStore()).location(photos.preview(principal,id)).build();
    }

    @PostMapping("/{id}")
    void decision(Principal principal,@PathVariable UUID id,@Valid @RequestBody Decision input) {
        photos.decide(principal,id,input.accepted(),input.reason());
    }

    record Decision(boolean accepted,@NotBlank @Size(max=800) String reason) {}
}
