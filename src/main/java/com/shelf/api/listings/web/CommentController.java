package com.shelf.api.listings.web;

import com.shelf.api.listings.domain.Discussion;
import com.shelf.api.listings.domain.Discussion.Comment;
import com.shelf.api.listings.service.CommentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notes/{material}/comments")
class CommentController {
    private final CommentService comments;
    CommentController(CommentService comments) { this.comments = comments; }

    record Input(@NotBlank @Size(max = 2000) String content, UUID parentId) {}

    @GetMapping
    Discussion discussion(@PathVariable UUID material, Principal principal) {
        return comments.discussion(material, principal);
    }

    @GetMapping("/suggestions")
    List<Discussion.Person> suggestions(@PathVariable UUID material, Principal principal,
            @RequestParam(defaultValue = "") @Pattern(regexp = "[a-zA-Z0-9_]{0,64}") String q) {
        return comments.suggestions(material, principal, q);
    }

    @PostMapping
    Comment create(@PathVariable UUID material, Principal principal, @Valid @RequestBody Input input) {
        return comments.create(material, principal, input.parentId(), input.content());
    }

    @PutMapping("/{id}")
    Comment edit(@PathVariable UUID material, @PathVariable UUID id, Principal principal, @Valid @RequestBody Input input) {
        return comments.edit(material, principal, id, input.content());
    }

    @DeleteMapping("/{id}")
    void delete(@PathVariable UUID material, @PathVariable UUID id, Principal principal) {
        comments.delete(material, principal, id);
    }

    @PutMapping("/{id}/like")
    Comment like(@PathVariable UUID material, @PathVariable UUID id, Principal principal, @RequestParam boolean enabled) {
        return comments.like(material, principal, id, enabled);
    }
}
