package com.shelf.community;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.*;

@HttpExchange("/v1/messages")
public interface Messaging {
    @PostExchange("/{peer}")
    void send(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestBody String text);
    @GetExchange("/unread")
    long unread(@RequestParam("viewer") UUID viewer);
    @PostExchange("/{peer}/read")
    void read(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestParam("through") long through);
    @GetExchange
    List<Map<String,Object>> inbox(@RequestParam("viewer") UUID viewer, @RequestParam int offset);
    @GetExchange("/{peer}")
    List<Map<String,Object>> conversation(@RequestParam("viewer") UUID viewer, @PathVariable("peer") UUID peer, @RequestParam long before);
}
