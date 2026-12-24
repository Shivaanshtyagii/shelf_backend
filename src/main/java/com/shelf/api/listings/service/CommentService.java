package com.shelf.api.listings.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.api.Assets;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.domain.Discussion;
import com.shelf.api.listings.domain.Discussion.Comment;
import com.shelf.api.listings.domain.Discussion.Person;
import com.shelf.api.listings.repository.CommentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.Principal;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class CommentService {
    private static final Pattern HANDLE = Pattern.compile("(?<![\\p{L}\\p{N}_@])@([A-Za-z0-9_]{1,64})(?![A-Za-z0-9_])");
    private final CommentRepository repository;
    private final NoteCommunityService notes;
    private final Accounts accounts;
    private final Assets assets;

    public CommentService(CommentRepository repository, NoteCommunityService notes, Accounts accounts, Assets assets) {
        this.repository = repository;
        this.notes = notes;
        this.accounts = accounts;
        this.assets = assets;
    }

    private Person person(CommentRepository.Author author) {
        URI photo = null;
        if (author.photoAssetId() != null && assets.configured()) {
            try { photo = assets.view(author.photoAssetId()); }
            catch (DomainException unavailable) { /* An unavailable avatar should not hide a discussion. */ }
        }
        return new Person(author.id(), author.username(), author.displayName(), photo);
    }

    public Discussion discussion(UUID material, Principal principal) {
        notes.note(material, principal);
        UUID viewer = principal == null ? null : accounts.current(principal).id();
        var comments = repository.comments(material, viewer);
        var ids = new HashSet<UUID>();
        if (viewer != null) ids.add(viewer);
        comments.forEach(c -> ids.add(c.authorId()));
        var people = new HashMap<UUID, Person>();
        for (var author : repository.people(ids)) people.put(author.id(), person(author));
        return new Discussion(viewer, people, comments);
    }

    public List<Person> suggestions(UUID material, Principal principal, String query) {
        var note = notes.note(material, principal);
        return repository.suggestions(material, note.ownerId(), query.toLowerCase(Locale.ROOT))
                .stream().map(this::person).toList();
    }

    private String[] mentions(String content) {
        var handles = HANDLE.matcher(content).results().map(m -> m.group(1).toLowerCase(Locale.ROOT)).distinct().toList();
        return repository.validMentions(handles);
    }

    @Transactional
    public Comment create(UUID material, Principal principal, UUID parent, String content) {
        notes.note(material, principal);
        var viewer = accounts.current(principal).id();
        var id = repository.create(material, viewer, parent, content.strip(), mentions(content));
        return repository.comment(material, id, viewer);
    }

    @Transactional
    public Comment edit(UUID material, Principal principal, UUID id, String content) {
        notes.note(material, principal);
        var viewer = accounts.current(principal).id();
        repository.edit(material, id, viewer, content.strip(), mentions(content));
        return repository.comment(material, id, viewer);
    }

    public void delete(UUID material, Principal principal, UUID id) {
        var note = notes.note(material, principal);
        var viewer = accounts.current(principal).id();
        repository.delete(material, id, viewer, viewer.equals(note.ownerId()));
    }

    @Transactional
    public Comment like(UUID material, Principal principal, UUID id, boolean enabled) {
        notes.note(material, principal);
        var viewer = accounts.current(principal).id();
        repository.like(material, id, viewer, enabled);
        return repository.comment(material, id, viewer);
    }
}
