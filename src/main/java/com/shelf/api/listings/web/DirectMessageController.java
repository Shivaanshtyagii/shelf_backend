package com.shelf.api.listings.web;

import com.shelf.api.accounts.api.Accounts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

    DirectMessageController(Messaging messaging, Accounts accounts) {
        this.messaging = messaging;
        this.accounts = accounts;
    }

    record Message(@NotBlank @Size(max=2000) String body) {}
    @PostMapping("/messages/{recipient}")
    void send(@PathVariable UUID recipient, Principal p,@Valid @RequestBody Message message) {
        messaging.send(accounts.current(p).id(),recipient,message.body());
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
