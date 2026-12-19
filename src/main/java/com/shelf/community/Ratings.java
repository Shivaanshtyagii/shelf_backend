package com.shelf.community;

import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.*;

@HttpExchange("/v1/ratings")
public interface Ratings {
    record Review(int stars, String body) {}
    record Summary(List<Map<String,Object>> myReview, List<Map<String,Object>> distribution,
                   List<Map<String,Object>> reviews) {}
    @PutExchange("/subjects/{kind}/{subject}")
    void submit(@PathVariable("kind") String kind, @PathVariable("subject") UUID subject,
                @RequestParam("viewer") UUID viewer, @RequestBody Review review);
    @GetExchange("/subjects/{kind}/{subject}")
    Summary summary(@PathVariable("kind") String kind, @PathVariable("subject") UUID subject,
                    @RequestParam(value="viewer", required=false) UUID viewer);
    @GetExchange("/authors/{author}")
    Map<String,Object> authorSummary(@PathVariable("author") UUID author);
}
