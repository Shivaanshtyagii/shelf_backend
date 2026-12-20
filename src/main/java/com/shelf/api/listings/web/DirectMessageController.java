package com.shelf.api.listings.web;

import com.shelf.api.accounts.api.Accounts;
import jakarta.validation.Valid;
import com.shelf.api.assets.api.Assets;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.shelf.community.Messaging;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class DirectMessageController {
    private final Messaging messaging;
    private final Accounts accounts;

    private final Assets assets;

    DirectMessageController(Messaging messaging, Accounts accounts, Assets assets) {
        this.assets = assets;
        this.messaging = messaging;
        this.accounts = accounts;
    }

    @GetMapping("/messages/people")
    List<Map<String,Object>> people(Principal p, @RequestParam String q) {
        return messaging.people(accounts.current(p).id(), q);
    }

    @GetMapping("/messages/people/{peer}")
    Messaging.Person person(Principal p, @PathVariable UUID peer) {
        accounts.current(p);
        return messaging.person(peer);
    }

    @GetMapping("/messages/people/{peer}/photo/{asset}")
    ResponseEntity<Void> photo(Principal p, @PathVariable UUID peer, @PathVariable UUID asset) {
        accounts.current(p);
        messaging.requirePhoto(peer, asset);
        return ResponseEntity.status(302).cacheControl(CacheControl.noStore())
                .location(assets.view(asset)).build();
    }

    record Delivery(@jakarta.validation.constraints.NotNull @Size(min=1, max=50) List<Long> ids) {}

    @PostMapping("/messages/delivered")
    void delivered(Principal p, @Valid @RequestBody Delivery receipt) {
        messaging.delivered(accounts.current(p).id(), receipt.ids());
    }

    @GetMapping("/messages/files/{id}")
    ResponseEntity<Void> file(Principal p, @PathVariable long id) {
        UUID attachment = messaging.file(accounts.current(p).id(), id);
        return ResponseEntity.status(302).cacheControl(CacheControl.noStore())
                .location(assets.download(attachment)).build();
    }

    @PostMapping("/messages/{recipient}")
    void send(@PathVariable UUID recipient, Principal p,@Valid @RequestBody Messaging.Draft message) {
        messaging.send(accounts.current(p).id(),recipient, message);
    }

    @GetMapping("/messages/unread")
    long unread(Principal p) {
        return messaging.unread(accounts.current(p).id());
    }

    @PostMapping("/messages/{peer}/read")
    void read(Principal p, @PathVariable UUID peer, @RequestParam long through) {
        messaging.read(accounts.current(p).id(), peer, through);
    }

    @GetMapping("/messages")
    List<Map<String,Object>> inbox(Principal p, @RequestParam(defaultValue="0") int offset) {
        return messaging.inbox(accounts.current(p).id(),offset);
    }

    @GetMapping("/messages/{peer}")
    List<Map<String,Object>> thread(Principal p,@PathVariable UUID peer,
                                   @RequestParam(defaultValue="9223372036854775807") long before) {
        return messaging.conversation(accounts.current(p).id(),peer,before);
    }
}
