package com.shelf.api.listings.service;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.repository.ContentModerationRepository;
import com.shelf.api.listings.repository.ListingRepository;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModerationEdgeCasesTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID id = UUID.randomUUID();
    private final ContentModerationRepository audit = mock(ContentModerationRepository.class);
    private final Listing listing = mock(Listing.class);
    private final AtomicInteger downloads = new AtomicInteger();
    private final AtomicInteger calls = new AtomicInteger();
    private final List<Long> delays = new ArrayList<>();
    private HttpServer server;
    private ContentModeration worker;
    private byte[] file;
    private int downloadStatus = 200;
    private int providerStatus = 200;
    private int failures;
    private String malformed;
    private String flaggedText = "FLAGGED_FIXTURE";
    private double imageScore;

    @BeforeEach
    void prepare() throws Exception {
        file = pdf(1, 0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            int status = downloads.incrementAndGet() == 1 ? downloadStatus : 200;
            byte[] content = status == 200 ? file : new byte[10000];
            exchange.sendResponseHeaders(status, content.length);
            try (var out = exchange.getResponseBody()) { out.write(content); }
        });
        server.createContext("/moderate", exchange -> {
            var inputs = json.readTree(exchange.getRequestBody().readAllBytes()).path("input");
            int status = calls.incrementAndGet() <= failures ? providerStatus : 200;
            var rows = new ArrayList<Map<String,Object>>();
            for (var input : inputs) {
                boolean flagged = input.isString() && input.asString().contains(flaggedText);
                rows.add(Map.of("flagged", flagged, "categories", Map.of("sexual", flagged),
                    "category_scores", Map.of("sexual", input.isString() ? 0 : imageScore)));
            }
            byte[] response = malformed == null ? json.writeValueAsBytes(Map.of("results", rows))
                : malformed.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, response.length);
            try (var out = exchange.getResponseBody()) { out.write(response); }
        });
        server.start();
        var base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        var assets = mock(Assets.class);
        var listings = mock(ListingRepository.class);
        var asset = UUID.randomUUID();
        when(listing.title()).thenReturn("good notes");
        when(listing.description()).thenReturn("good");
        when(listing.scope()).thenReturn(Listing.Scope.EXPLORE);
        when(listing.assetId()).thenReturn(asset);
        when(assets.view(asset)).thenReturn(base.resolve("/file"));
        when(listings.find(id, false)).thenReturn(Optional.of(listing));
        when(audit.work(id)).thenReturn(Optional.of(Map.of("revision", 3, "trusted", true, "signals", "[]")));
        worker = new ContentModeration(audit, listings, assets, mock(ApplicationEventPublisher.class),
                json, "local-only", base.resolve("/moderate")) {
            @Override void pauseBeforeRetry(Duration delay) { delays.add(delay.toSeconds()); }
        };
    }

    @AfterEach void close() {
        server.stop(0);
        worker.shutdown();
    }

    private static byte[] pdf(int count, int flaggedPage) throws Exception {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int n = 1; n <= count; n++) {
                var page = new PDPage();
                doc.addPage(page);
                if (flaggedPage == 0) continue;
                try (var stream = new PDPageContentStream(doc, page)) {
                    stream.beginText();
                    stream.setFont(font, 12);
                    stream.newLineAtOffset(20, 50);
                    stream.showText(n == flaggedPage ? "FLAGGED_FIXTURE" : "Chapter " + n);
                    stream.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private void expect(String status) {
        worker.scan(id);
        verify(audit).finish(eq(id), eq(3), eq(status), anyString(), anyString(), anyString(), nullable(String.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sexx", "sexxxxxx", "sex", "SEX!", "Ｐｏｒｎ", "p\u200born", "Nudes", "sex tape", "xxx"})
    void blocksExplicitTitleAndDescriptionBeforeUpload(String value) {
        for (var fields : List.of(List.of(value, "Notes"), List.of("Notes", value))) {
            assertThatThrownBy(() -> worker.validateText(fields, true)).isInstanceOf(DomainException.class)
                .hasMessageContaining("Explicit content");
        }
        assertThat(calls.get()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ISR notes", "Unit XXX: Numerical methods", "Sex education", "Sex chromosomes",
        "Middlesex University", "डेटा संरचना", "Biology and sexual reproduction", "Chapter XXX"})
    void allowsAcademicTitles(String title) {
        worker.validateText(List.of(title, "Worked exercises"), true);
        assertThat(calls.get()).isOne();
    }

    @Test void providerFlagsTitleWithoutLocalKeyword() {
        when(listing.title()).thenReturn(flaggedText);
        assertThatThrownBy(() -> worker.validateText(List.of(flaggedText, "Study"), true))
            .isInstanceOf(DomainException.class).hasMessageContaining("disallowed");
        expect("QUARANTINED");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 8, 9, 17, 18})
    void findsFlaggedTextEvenOutsideVisualSamplesAndAcrossBatches(int page) throws Exception {
        file = pdf(18, page);
        worker.scan(id);
        verify(audit).finish(eq(id), eq(3), eq("QUARANTINED"), eq("[1,5,10,14,18]"),
            eq("[" + page + "]"), contains("sexual"), contains(flaggedText));
    }

    @ParameterizedTest
    @CsvSource({"0,APPROVED", "0.39999,APPROVED", "0.40,PENDING_REVIEW", "0.70,PENDING_REVIEW"})
    void visualThresholdOnImageOnlyPdf(double score, String outcome) {
        imageScore = score;
        expect(outcome);
    }

    @Test void zeroPagePdfNeverPublishes() throws Exception {
        file = pdf(0, 0);
        expect("PENDING_REVIEW");
    }

    @Test void corruptPdfNeverPublishes() {
        file = new byte[]{1,2,3};
        expect("PENDING_REVIEW");
    }

    @Test void temporaryStorageFailureRecovers() {
        downloadStatus = 503;
        expect("APPROVED");
        assertThat(downloads.get()).isEqualTo(2);
    }

    @Test void missingStorageObjectIsNotApproved() {
        downloadStatus = 404;
        expect("PENDING_REVIEW");
        assertThat(downloads.get()).isOne();
    }

    @ParameterizedTest
    @CsvSource({"429,3,APPROVED,5", "429,4,PENDING_REVIEW,4", "503,2,APPROVED,4",
        "503,3,PENDING_REVIEW,3", "401,1,PENDING_REVIEW,1", "403,1,PENDING_REVIEW,1"})
    void boundsRetries(int status, int times, String outcome, int total) {
        providerStatus = status;
        failures = times;
        expect(outcome);
        assertThat(calls.get()).isEqualTo(total);
        if (status == 429) assertThat(delays).containsExactly(10L,30L,60L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "not json", "{\"results\":[]}", "{\"results\":[{},{}]}",
        "{\"results\":[{\"flagged\":false},{\"flagged\":false}]}"})
    void missingOrMalformedResultsNeverPublish(String response) {
        malformed = response;
        expect("PENDING_REVIEW");
    }

    @Test void staleOrManuallyDecidedJobSkipsScan() {
        when(audit.work(id)).thenReturn(Optional.empty());
        worker.scan(id);
        assertThat(calls.get()).isZero();
        verify(audit, never()).finish(any(), anyInt(), any(), any(), any(), any(), any());
    }
}
