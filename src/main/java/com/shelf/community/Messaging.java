package com.shelf.community;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.*;

@HttpExchange("/v1/messages")
public interface Messaging {
    record Draft(String body, UUID attachment, String filename) {}

    @GetExchange("/people")
    List<Map<String,Object>> people(@RequestParam("viewer") UUID viewer, @RequestParam("q") String query);
    @PostExchange("/delivered")
    void delivered(@RequestParam("viewer") UUID viewer, @RequestBody List<Long> ids);
    @GetExchange("/files/{id}")
    UUID file(@RequestParam("viewer") UUID viewer, @PathVariable("id") long id);
    @PostExchange("/{peer}")
    void send(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestBody Draft draft);
    @GetExchange("/unread")
    long unread(@RequestParam("viewer") UUID viewer);
    @PostExchange("/{peer}/read")
    void read(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestParam("through") long through);
    @GetExchange
    List<Map<String,Object>> inbox(@RequestParam("viewer") UUID viewer, @RequestParam int offset);
    @GetExchange("/{peer}")
    List<Map<String,Object>> conversation(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestParam long before);
}
