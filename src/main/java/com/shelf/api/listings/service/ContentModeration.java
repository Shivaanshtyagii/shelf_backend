package com.shelf.api.listings.service;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.domain.ListingDraft;
import com.shelf.api.listings.repository.ContentModerationRepository;
import com.shelf.api.listings.repository.ListingRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

@Service
class ContentModeration {
    record Work(UUID id) {}
    private final ContentModerationRepository audit;
    private final ListingRepository listings;
    private final Assets assets;
    private final ApplicationEventPublisher events;
    private final java.util.concurrent.ExecutorService worker = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
        java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(64),
        new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    private final JsonMapper json;
    private final String key;
    private int requests;
    private final HttpClient http;
    private final URI endpoint;

    @org.springframework.beans.factory.annotation.Autowired
    ContentModeration(ContentModerationRepository audit, ListingRepository listings, Assets assets,
                      ApplicationEventPublisher events, JsonMapper json,
                      @Value("${SHELF_OPENAI_MODERATION_KEY:${OPENAI_API_KEY:}}") String key) {
        this(audit, listings, assets, events, json, key,
            URI.create("https://api.openai.com/v1/moderations"));
    }

    ContentModeration(ContentModerationRepository audit, ListingRepository listings, Assets assets,
                      ApplicationEventPublisher events, JsonMapper json,
                      String key, URI endpoint) {
        this.endpoint = endpoint;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.audit=audit; this.listings=listings; this.assets=assets;
        this.events=events; this.json=json; this.key=key;
    }

    private static final java.util.regex.Pattern EXPLICIT_TERMS = java.util.regex.Pattern.compile(
        "\\b(?:porn(?:ography|ographic|o)?|hentai|xxx|sex\\s+tape|nudes?)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String metadata(String... fields) {
        return String.join("\n", Arrays.stream(fields).filter(Objects::nonNull).toList());
    }

    static String metadata(ListingDraft input) {
        return metadata(input.title(), input.description(), input.subject(), input.branch(),
                input.customMaterialType(), input.brandModel(), input.pickupLocation());
    }

    static String metadata(Listing listing) {
        return metadata(listing.title(), listing.description(), listing.subject(), listing.branch(),
                listing.customMaterialType(), listing.brandModel(), listing.pickupLocation());
    }

    void validateText(String text, boolean enabled) {
        String normalized = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC);
        if (EXPLICIT_TERMS.matcher(normalized).find()) {
            throw DomainException.badRequest("Explicit content is not allowed in listing details. Please revise the text.");
        }
        if (!enabled || key.isBlank()) return;
        var result = new Result();
        try {
            classify(Map.of("type", "text", "text", text), result, new LinkedHashSet<>());
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw DomainException.unavailable("Text moderation is temporarily unavailable. Please try again.");
        }
        if (result.flagged) {
            throw DomainException.badRequest("Your listing details contain disallowed content. Please revise the text.");
        }
    }

    void enqueue(UUID id, int revision, boolean verified, String signals) {
        audit.enqueue(id, revision, verified, signals);
        events.publishEvent(new Work(id));
    }

    void rememberDraft(UUID id, int revision, String signals) { audit.enqueue(id, revision, false, signals); }

    void manual(UUID id, String status) { audit.manual(id, status); }

    @TransactionalEventListener
    void afterCommit(Work work) { worker.execute(() -> scan(work.id())); }

    @Scheduled(cron="0 0 */6 * * *")
    void recover() { if (!key.isBlank()) audit.pending().forEach(id -> worker.execute(() -> scan(id))); }

    @jakarta.annotation.PreDestroy
    void shutdown() { worker.shutdownNow(); }

    synchronized void scan(UUID id) {
        var job = audit.work(id).orElse(null);
        if (job == null) return;
        if (key.isBlank()) { audit.unavailable(id); return; }
        requests = 0;
        int revision = (Integer) job.get("revision");
        var pages = new ArrayList<Integer>();
        var flagged = new ArrayList<Integer>();
        var reasons = new LinkedHashSet<String>();
        var result = new Result();
        String snippet = null;
        try {
            var listing = listings.find(id, false).orElseThrow();
            check(Map.of("type","text","text", metadata(listing)), result, reasons);
            if (result.flagged || result.borderline) snippet = listing.title();
            var ids = new ArrayList<UUID>();
            ids.add(listing.assetId()); ids.addAll(listings.photos(id));
            for (UUID asset : ids) {
                if (asset == null) throw new IOException("Missing attachment");
                Path file = Files.createTempFile("shelf-moderation-", ".bin");
                try {
                    var request = HttpRequest.newBuilder(assets.view(asset)).timeout(Duration.ofSeconds(60)).GET().build();
                    var response = http.send(request, HttpResponse.BodyHandlers.ofFile(file));
                    if (response.statusCode()!=200 || Files.size(file)>256L*1024*1024) throw new IOException("Attachment unavailable");
                    if (listing.scope() == com.shelf.api.listings.api.Listing.Scope.CAMPUS_MARKETPLACE) {
                        var image = ImageIO.read(file.toFile());
                        if (image == null) throw new IOException("Unreadable image");
                        checkImage(image, result, reasons);
                    } else {
                        try (var pdf = Loader.loadPDF(file.toFile())) {
                            var renderer = new PDFRenderer(pdf);
                            for (int page : samplePages(pdf.getNumberOfPages())) {
                                pages.add(page);
                                var visual = new Result();
                                var box = pdf.getPage(page-1).getCropBox();
                                float scale = Math.min(1.5f, 1024f / Math.max(box.getWidth(),box.getHeight()));
                                checkImage(renderer.renderImage(page-1, scale), visual, reasons);
                                if (visual.flagged || visual.borderline) flagged.add(page);
                                result.merge(visual);
                            }
                            var stripper = new PDFTextStripper();
                            for (int page=1; page<=pdf.getNumberOfPages(); page++) {
                                stripper.setStartPage(page); stripper.setEndPage(page);
                                String text=stripper.getText(pdf);
                                for (int start=0; start<text.length(); start+=6000) {
                                    var chunk=text.substring(start,Math.min(text.length(),start+6000));
                                    if (chunk.isBlank()) continue;
                                    var part=new Result();
                                    check(Map.of("type","text","text",chunk),part,reasons);
                                    if (part.flagged || part.borderline) {
                                        if (!flagged.contains(page)) flagged.add(page);
                                        if (snippet==null) snippet=chunk.substring(0,Math.min(300,chunk.length()));
                                    }
                                    result.merge(part);
                                }
                            }
                        }
                    }
                } finally { Files.deleteIfExists(file); }
            }
            boolean hint = Boolean.TRUE.equals(job.get("asset_hint")) || json.readTree((String)job.get("signals")).findValues("clientFlagHint").stream().anyMatch(node -> node.asBoolean());
            if (hint) reasons.add("Client scan requires review");
            if (!Boolean.TRUE.equals(job.get("trusted"))) reasons.add("First-time or unverified uploader");
            String status=result.flagged ? "QUARANTINED" : result.borderline || hint || !Boolean.TRUE.equals(job.get("trusted")) ? "PENDING_REVIEW" : "APPROVED";
            audit.finish(id,revision,status,json.writeValueAsString(pages),json.writeValueAsString(flagged),json.writeValueAsString(reasons),snippet);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            reasons.add("Scanner unavailable or scan incomplete");
            audit.finish(id,revision,result.flagged?"QUARANTINED":"PENDING_REVIEW",json.writeValueAsString(pages),json.writeValueAsString(flagged),json.writeValueAsString(reasons),snippet);
        }
    }

    static List<Integer> samplePages(int count) {
        if (count<=3) return java.util.stream.IntStream.rangeClosed(1,count).boxed().toList();
        return Arrays.stream(count<=12?new double[]{0,.5,1}:new double[]{0,.25,.5,.75,1})
            .mapToInt(f -> 1+(int)Math.round((count-1)*f)).distinct().boxed().toList();
    }

    private void checkImage(BufferedImage source, Result result, Set<String> reasons) throws Exception {
        double scale=Math.min(1,1024.0/Math.max(source.getWidth(),source.getHeight()));
        var image=new BufferedImage(Math.max(1,(int)(source.getWidth()*scale)),Math.max(1,(int)(source.getHeight()*scale)),BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        graphics.drawImage(source,0,0,image.getWidth(),image.getHeight(),null); graphics.dispose();
        var bytes=new ByteArrayOutputStream(); ImageIO.write(image,"jpeg",bytes);
        check(Map.of("type","image_url","image_url",Map.of("url","data:image/jpeg;base64,"+Base64.getEncoder().encodeToString(bytes.toByteArray()))),result,reasons);
    }

    private void check(Map<String,?> input, Result result, Set<String> reasons) throws Exception {
        if (++requests > 100) throw new IOException("Scan budget reached");
        classify(input, result, reasons);
    }

    private void classify(Map<String,?> input, Result result, Set<String> reasons) throws Exception {
        var request=HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+key).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("model","omni-moderation-latest","input",List.of(input))))).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString());
        if (response.statusCode()!=200) throw new IOException("Moderation unavailable");
        var row=json.readTree(response.body()).path("results").path(0);
        if (!row.path("flagged").isBoolean()) throw new IOException("Invalid moderation result");
        result.flagged |= row.path("flagged").asBoolean();
        for (String category : List.of("sexual","sexual/minors")) {
            if (row.path("categories").path(category).asBoolean() || row.path("category_scores").path(category).asDouble()>=.40) {
                reasons.add(category); result.borderline=true;
            }
        }
        if (row.path("flagged").asBoolean()) reasons.add("OpenAI moderation flagged content");
    }

    private static class Result {
        boolean flagged, borderline;
        void merge(Result other) { flagged|=other.flagged; borderline|=other.borderline; }
    }
}
