package com.shelf.api.assets.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.integration.PrivateStorage;
import com.shelf.api.assets.repository.AssetRepository;
import com.shelf.api.assets.repository.PhotoModerationRepository;
import com.shelf.api.common.error.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.Principal;
import java.time.*;
import java.util.*;

@Service
public class PhotoModeration {
    record Work(UUID id) {}
    private final PhotoModerationRepository queue;
    private final AssetRepository files;
    private final PrivateStorage storage;
    private final Accounts accounts;
    private final ApplicationEventPublisher events;
    private final java.util.concurrent.ExecutorService worker = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
        java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(64),
        new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    private final JsonMapper json;
    private final String key;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    PhotoModeration(PhotoModerationRepository queue,AssetRepository files,PrivateStorage storage,Accounts accounts,
                    ApplicationEventPublisher events,JsonMapper json,
                    @Value("${SHELF_OPENAI_MODERATION_KEY:${OPENAI_API_KEY:}}") String key) {
        this.queue=queue;this.files=files;this.storage=storage;this.accounts=accounts;this.events=events;
        this.json=json;this.key=key;
    }

    void enqueue(UUID id,UUID owner,boolean hint) {
        if(!queue.enqueue(id,owner,hint)) throw DomainException.conflict("A profile photo is already awaiting review.");
        events.publishEvent(new Work(id));
    }

    @TransactionalEventListener
    void afterCommit(Work work) { worker.execute(()->scan(work.id())); }

    @Scheduled(cron="0 0 */6 * * *")
    void recover() { if(!key.isBlank()) queue.pending().forEach(id -> worker.execute(() -> scan(id))); }

    @jakarta.annotation.PreDestroy
    void shutdown() { worker.shutdownNow(); }

    synchronized void scan(UUID id) {
        var row=queue.work(id).orElse(null);
        if(row==null) return;
        if(key.isBlank()) { queue.unavailable(id); return; }
        try {
            var asset=files.byId(id).orElseThrow();
            Path file=Files.createTempFile("shelf-photo-review-", ".image");
            try {
                var meta=storage.headObject(asset.storageKey()).orElseThrow();
                storage.fetch(asset.storageKey(),meta.etag(),file);
                var input=Map.of("type","image_url","image_url",Map.of("url","data:"+asset.mediaType()+";base64,"+Base64.getEncoder().encodeToString(Files.readAllBytes(file))));
                var request=HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/moderations"))
                    .timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+key).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("model","omni-moderation-latest","input",List.of(input))))).build();
                var response=http.send(request,HttpResponse.BodyHandlers.ofString());
                if(response.statusCode()!=200) throw new IOException();
                var result=json.readTree(response.body()).path("results").path(0);
                if(!result.path("flagged").isBoolean()) throw new IOException();
                boolean flagged=result.path("flagged").asBoolean();
                boolean borderline=result.path("category_scores").path("sexual").asDouble()>=.40 || result.path("category_scores").path("sexual/minors").asDouble()>=.40;
                boolean hint=Boolean.TRUE.equals(row.get("client_hint"));
                queue.decide(id,flagged?"QUARANTINED":borderline||hint?"PENDING_REVIEW":"APPROVED",
                    flagged?"OpenAI moderation flagged this photo":borderline||hint?"Potential explicit content":"Clean scan",null);
            } finally { Files.deleteIfExists(file); }
        } catch(Exception ex) {
            if(ex instanceof InterruptedException) Thread.currentThread().interrupt();
            queue.decide(id,"PENDING_REVIEW","Scanner unavailable or scan incomplete",null);
        }
    }

    public List<Map<String,Object>> queue(Principal principal) { accounts.moderator(principal); return queue.queue(); }

    public URI preview(Principal principal,UUID id) {
        accounts.moderator(principal);
        if(queue.queue().stream().noneMatch(row->id.equals(row.get("asset_id")))) throw DomainException.missing("Photo unavailable.");
        try { return storage.inlineLink(files.byId(id).orElseThrow().storageKey()); }
        catch(IOException ex) { throw DomainException.unavailable("Photo unavailable."); }
    }

    public void decide(Principal principal,UUID id,boolean approve,String reason) {
        var moderator=accounts.moderator(principal);
        if(!queue.decide(id,approve?"APPROVED":"REJECTED", reason,moderator.id())) throw DomainException.conflict("Photo is no longer awaiting review.");
    }
}
