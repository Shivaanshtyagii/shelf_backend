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
    private record PageText(int page, String text) {}
    private static final int TEXT_BATCH_SIZE = 8;
    private static final int MAX_SCAN_REQUESTS = 100;
    private static final int MAX_RETRIES = 2;
    private static final int[] RATE_LIMIT_DELAYS = {10, 30, 60};
    private static final class ScannerHttpFailure extends IOException {
        private final int status;
        ScannerHttpFailure(int status) {
            super("Moderation service returned HTTP " + status);
            this.status = status;
        }
    }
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
        "\\b(?:porn(?:ography|ographic|o|hub)?|hentai|sexx+|xxx|blowjobs?|handjobs?|cumshots?|sex\\h+tape|nudes?)\\b",
        java.util.regex.Pattern.CASE_INSENSITIVE);

    private static boolean explicitDetails(List<String> fields) {
        for (String field : fields) {
            String text = java.text.Normalizer.normalize(field, java.text.Normalizer.Form.NFKC)
                .replaceAll("\\p{Cf}", "").strip();
            if (text.matches("(?i)sex\\p{Punct}*")) return true;
            text = text.replaceAll("(?i)\\b(unit|chapter|section|volume|part)\\h+xxx\\b", "$1 30");
            if (EXPLICIT_TERMS.matcher(text).find()) return true;
        }
        return false;
    }

    private static String metadata(String... fields) {
        return String.join("\n", Arrays.stream(fields).filter(Objects::nonNull).toList());
    }

    static List<String> metadata(ListingDraft input) {
        return List.of(input.title(), input.description(), metadata(input.subject(), input.examName(),
                input.topics() == null ? null : String.join(" ", input.topics()), input.branch(),
                input.customMaterialType(), input.brandModel(), input.pickupLocation()));
    }

    static List<String> metadata(Listing listing) {
        return List.of(listing.title(), listing.description(), metadata(listing.subject(), listing.examName(),
                listing.topics() == null ? null : String.join(" ", listing.topics()), listing.branch(),
                listing.customMaterialType(), listing.brandModel(), listing.pickupLocation()));
    }

    void validateText(List<String> fields, boolean enabled) {
        if (explicitDetails(fields)) {
            throw DomainException.badRequest("Explicit content is not allowed in listing details. Please revise the text.");
        }
        // Without a configured scanner, publication stays private in the moderator queue.
        if (!enabled || key.isBlank()) return;
        var result = new Result();
        try {
            classifyText(fields, result, new LinkedHashSet<>());
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw DomainException.unavailable("Text moderation is temporarily unavailable. Please try again.");
        }
        if (result.flagged || result.borderline) {
            throw DomainException.badRequest("Your listing details contain disallowed content. Please revise the text.");
        }
    }

    void enqueue(UUID id, int revision, boolean verified, String signals) {
        audit.enqueue(id, revision, verified, signals);
        events.publishEvent(new Work(id));
    }

    void rememberDraft(UUID id, int revision, String signals) { audit.enqueue(id, revision, false, signals); }

    void attachmentsChanged(UUID id) { audit.clearClientSignals(id); }

    void manual(UUID id, String status) { audit.manual(id, status); }

    @TransactionalEventListener
    void afterCommit(Work work) { worker.execute(() -> scan(work.id())); }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void resumeInterruptedScans() {
        if (!key.isBlank()) {
            audit.reopenRateLimitedScans();
            recover();
        }
    }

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
        String stage = "listing details";
        try {
            var listing = listings.find(id, false).orElseThrow();
            var fields = metadata(listing);
            if (explicitDetails(fields)) {
                result.flagged = true;
                reasons.add("Explicit listing details");
            }
            for (var row : scanInputs(fields.stream().filter(field -> !field.isBlank()).toList())) {
                applyResult(row, result, reasons);
            }
            if (result.flagged || result.borderline) snippet = listing.title();
            var ids = new ArrayList<UUID>();
            ids.add(listing.assetId()); ids.addAll(listings.photos(id));
            for (UUID asset : ids) {
                stage = "attachment download";
                if (asset == null) throw new IOException("Missing attachment");
                Path file = Files.createTempFile("shelf-moderation-", ".bin");
                try {
                    var request = HttpRequest.newBuilder(assets.view(asset)).timeout(Duration.ofSeconds(60)).GET().build();
                    download(request, file);
                    if (listing.scope() == com.shelf.api.listings.api.Listing.Scope.CAMPUS_MARKETPLACE) {
                        stage = "attachment image";
                        var image = ImageIO.read(file.toFile());
                        if (image == null) throw new IOException("Unreadable image");
                        checkImage(image, result, reasons);
                    } else {
                        stage = "PDF opening";
                        try (var pdf = Loader.loadPDF(file.toFile())) {
                            if (pdf.isEncrypted() || pdf.getNumberOfPages() == 0) throw new IOException("Invalid PDF");
                            var renderer = new PDFRenderer(pdf);
                            for (int page : samplePages(pdf.getNumberOfPages())) {
                                stage = "PDF image on page " + page;
                                var visual = new Result();
                                var box = pdf.getPage(page-1).getCropBox();
                                float scale = Math.min(1.5f, 1024f / Math.max(box.getWidth(),box.getHeight()));
                                checkImage(renderer.renderImage(page-1, scale), visual, reasons);
                                pages.add(page);
                                if (visual.flagged || visual.borderline) flagged.add(page);
                                result.merge(visual);
                            }
                            var stripper = new PDFTextStripper();
                            var batch = new ArrayList<PageText>(TEXT_BATCH_SIZE);
                            for (int page=1; page<=pdf.getNumberOfPages(); page++) {
                                stage = "PDF text on page " + page;
                                stripper.setStartPage(page); stripper.setEndPage(page);
                                String text=stripper.getText(pdf);
                                for (int start=0; start<text.length(); start+=6000) {
                                    var chunk=text.substring(start,Math.min(text.length(),start+6000));
                                    if (chunk.isBlank()) continue;
                                    batch.add(new PageText(page, chunk));
                                    if (batch.size() == TEXT_BATCH_SIZE) {
                                        stage = "PDF text starting on page " + batch.getFirst().page();
                                        snippet = checkPageText(batch, result, reasons, flagged, snippet);
                                        batch.clear();
                                    }
                                }
                            }
                            if (!batch.isEmpty()) {
                                stage = "PDF text starting on page " + batch.getFirst().page();
                                snippet = checkPageText(batch, result, reasons, flagged, snippet);
                            }
                        }
                    }
                } finally { Files.deleteIfExists(file); }
            }
            stage = "client scan results";
            boolean hint = requiresClientReview(json.readTree((String) job.get("signals")), pages);
            if (hint) reasons.add("Client scan requires review");
            if (!Boolean.TRUE.equals(job.get("trusted"))) reasons.add("First-time or unverified uploader");
            String status=result.flagged ? "QUARANTINED" : result.borderline || hint || !Boolean.TRUE.equals(job.get("trusted")) ? "PENDING_REVIEW" : "APPROVED";
            audit.finish(id,revision,status,json.writeValueAsString(pages),json.writeValueAsString(flagged),json.writeValueAsString(reasons),snippet);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                return;
            }
            reasons.add(ex instanceof ScannerHttpFailure failure
                ? "Scan incomplete during " + stage + " (moderation service HTTP " + failure.status + (failure.status == 429 ? ", retries exhausted)" : ")")
                : "Scan incomplete during " + stage);
            audit.finish(id,revision,result.flagged?"QUARANTINED":"PENDING_REVIEW",json.writeValueAsString(pages),json.writeValueAsString(flagged),json.writeValueAsString(reasons),snippet);
        }
    }

    private void download(HttpRequest request, Path file) throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            int status;
            try {
                status = http.send(request, HttpResponse.BodyHandlers.ofFile(file,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)).statusCode();
            } catch (IOException failure) {
                if (attempt >= MAX_RETRIES) throw failure;
                pauseBeforeRetry(Duration.ofSeconds(attempt + 1));
                continue;
            }
            if (status == 200 && Files.size(file) <= 256L * 1024 * 1024) return;
            if (status < 500 || attempt >= MAX_RETRIES) throw new IOException("Attachment unavailable");
            pauseBeforeRetry(Duration.ofSeconds(attempt + 1));
        }
    }

    // Only completed PDF image checks can resolve a borderline browser prediction.
    static boolean requiresClientReview(tools.jackson.databind.JsonNode signals, List<Integer> checkedPages) {
        for (var signal : signals) {
            var score = signal.path("maxScore");
            if (score.isNumber() && score.asDouble() > .70) return true;
            if (!signal.path("clientFlagHint").asBoolean()) continue;
            var samples = signal.path("sampledPages");
            if (!score.isNumber() || score.asDouble() < .40
                    || !samples.isArray() || samples.isEmpty()) return true;
            for (var page : samples) {
                if (!page.isInt() || !checkedPages.contains(page.asInt())) return true;
            }
        }
        return false;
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
        var rows = scanInputs(List.of(input));
        applyResult(rows.get(0), result, reasons);
    }

    private String checkPageText(List<PageText> batch, Result result, Set<String> reasons,
                                 List<Integer> flagged, String snippet) throws Exception {
        tools.jackson.databind.JsonNode rows;
        try {
            rows = scanInputs(batch.stream().map(PageText::text).toList());
        } catch (ScannerHttpFailure failure) {
            if (batch.size() == 1 || (failure.status != 400 && failure.status != 413)) throw failure;
            int middle = batch.size() / 2;
            snippet = checkPageText(batch.subList(0, middle), result, reasons, flagged, snippet);
            return checkPageText(batch.subList(middle, batch.size()), result, reasons, flagged, snippet);
        }
        for (int i = 0; i < batch.size(); i++) {
            var part = new Result();
            applyResult(rows.get(i), part, reasons);
            result.merge(part);
            if (part.flagged || part.borderline) {
                var chunk = batch.get(i);
                if (!flagged.contains(chunk.page())) flagged.add(chunk.page());
                if (snippet == null) snippet = chunk.text().substring(0, Math.min(300, chunk.text().length()));
            }
        }
        return snippet;
    }

    private tools.jackson.databind.JsonNode scanInputs(List<?> inputs) throws Exception {
        return classifyInputs(inputs, true);
    }

    private void classifyText(List<String> fields, Result result, Set<String> reasons) throws Exception {
        var inputs = fields.stream().filter(field -> !field.isBlank()).toList();
        for (var row : classifyInputs(inputs, false)) applyResult(row, result, reasons);
    }

    private tools.jackson.databind.JsonNode classifyInputs(List<?> inputs, boolean background) throws Exception {
        var request=HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+key).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("model","omni-moderation-latest","input",inputs)))).build();
        for (int attempt = 0; ; attempt++) {
            if (background && ++requests > MAX_SCAN_REQUESTS) throw new IOException("Scan budget reached");
            long delaySeconds = attempt + 1;
            try {
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status == 200) {
                    var rows = json.readTree(response.body()).path("results");
                    if (!rows.isArray() || rows.size() != inputs.size()) throw new IOException("Incomplete moderation result");
                    for (var row : rows) {
                        if (!row.path("flagged").isBoolean() || !row.path("categories").path("sexual").isBoolean()
                                || !row.path("category_scores").path("sexual").isNumber()) {
                            throw new IOException("Invalid moderation result");
                        }
                    }
                    return rows;
                }
                if (!background || (status != 429 && status < 500)) throw new ScannerHttpFailure(status);
                if (status == 429) {
                    if (attempt >= RATE_LIMIT_DELAYS.length) throw new ScannerHttpFailure(status);
                    delaySeconds = RATE_LIMIT_DELAYS[attempt];
                } else if (attempt >= MAX_RETRIES) {
                    throw new ScannerHttpFailure(status);
                }
                long retryAfter = response.headers().firstValue("Retry-After")
                    .map(ContentModeration::retryAfterSeconds).orElse(0L);
                delaySeconds = Math.max(delaySeconds, retryAfter);
                if (delaySeconds > 120) throw new ScannerHttpFailure(status);
            } catch (IOException failure) {
                if (failure instanceof ScannerHttpFailure || !background || attempt >= MAX_RETRIES) throw failure;
            }
            pauseBeforeRetry(Duration.ofSeconds(delaySeconds));
        }
    }

    static long retryAfterSeconds(String header) {
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException ignored) {
            try {
                var target = ZonedDateTime.parse(header, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME);
                return Math.max(0, Duration.between(Instant.now(), target.toInstant()).toSeconds() + 1);
            } catch (java.time.format.DateTimeParseException invalid) {
                return 0;
            }
        }
    }

    void pauseBeforeRetry(Duration duration) throws InterruptedException {
        Thread.sleep(duration);
    }

    private void applyResult(tools.jackson.databind.JsonNode row, Result result, Set<String> reasons) {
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
