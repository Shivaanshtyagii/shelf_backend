package com.shelf.api.listings.service;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.repository.ContentModerationRepository;
import com.shelf.api.listings.repository.ListingRepository;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import java.io.ByteArrayOutputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

class ContentModerationTest {
    @Test
    void cleanTrustedPdfApproves() throws Exception { scan(true, false, false, false, false, "APPROVED"); }

    @Test
    void cleanTrustedPdfAtUploadPageLimitApproves() throws Exception {
        scan(true, false, false, false, false, "APPROVED", 200, false);
    }

    @Test
    void cleanPdfApprovesAfterRetryAndSmallerTextBatches() throws Exception {
        scan(true, false, false, false, false, "APPROVED", 5, true);
    }

    @Test
    void cleanFirstUploadNeedsReview() throws Exception { scan(false, false, false, false, false, "PENDING_REVIEW"); }

    @Test
    void cleanServerScanResolvesBorderlinePdfHint() throws Exception { scan(true, true, false, false, false, "APPROVED"); }

    @Test
    void photoHintStillNeedsReview() throws Exception { scan(true, true, false, true, false, "PENDING_REVIEW"); }

    @Test
    void unconfirmedPagesAndStrongAssetHintsStayInReview() {
        var mapper = JsonMapper.builder().build();
        var signals = mapper.readTree("""
            [{"clientFlagHint":true,"maxScore":0.4384,"sampledPages":[1,8,14,21,27]}]
            """);
        assertThat(ContentModeration.requiresClientReview(signals, List.of(1,8,14,21))).isTrue();
        assertThat(ContentModeration.requiresClientReview(signals, List.of(1,8,14,21,27))).isFalse();
        var mixed = mapper.readTree("""
            [{"clientFlagHint":true,"maxScore":0.4384,"sampledPages":[1]},
             {"clientFlagHint":true,"maxScore":0.89,"sampledPages":[1]}]
            """);
        assertThat(ContentModeration.requiresClientReview(mixed, List.of(1))).isTrue();
    }

    @Test
    void flaggedSamplePageQuarantines() throws Exception { scan(true, false, true, false, false, "QUARANTINED"); }

    @Test
    void cleanMarketplacePhotoApproves() throws Exception { scan(true, false, false, true, false, "APPROVED"); }

    @Test
    void flaggedDescriptionQuarantinesCleanPdf() throws Exception { scan(true, false, false, false, true, "QUARANTINED"); }

    private void scan(boolean trusted, boolean hint, boolean flagged, boolean photo, boolean titleFlagged, String expected) throws Exception {
        scan(trusted, hint, flagged, photo, titleFlagged, expected, 5, false);
    }

    private void scan(boolean trusted, boolean hint, boolean flagged, boolean photo, boolean titleFlagged, String expected,
                      int pageCount, boolean providerFailures) throws Exception {
        var id=UUID.randomUUID(); var asset=UUID.randomUUID();
        var listing=mock(Listing.class);
        when(listing.title()).thenReturn("Study material");
        when(listing.description()).thenReturn("Notes");
        when(listing.assetId()).thenReturn(asset);
        when(listing.scope()).thenReturn(photo ? Listing.Scope.CAMPUS_MARKETPLACE : Listing.Scope.EXPLORE);
        var listings=mock(ListingRepository.class);
        when(listings.find(id,false)).thenReturn(Optional.of(listing));
        when(listings.photos(id)).thenReturn(List.of());
        var audit=mock(ContentModerationRepository.class);
        String signals = hint ? """
            [{"clientFlagHint":true,"maxScore":0.4384,"sampledPages":[1,3,5]}]
            """ : "[]";
        when(audit.work(id)).thenReturn(Optional.of(Map.of("revision",1,"trusted",trusted,"signals",signals)));
        byte[] pdf;
        if (photo) {
            var bytes=new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32,32,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);
            pdf=bytes.toByteArray();
        } else try(var document=new PDDocument(); var bytes=new ByteArrayOutputStream()) {
            var font = new org.apache.pdfbox.pdmodel.font.PDType1Font(
                org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA);
            for (int i = 0; i < pageCount; i++) {
                var page = new PDPage();
                document.addPage(page);
                try (var stream = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(font, 12);
                    stream.newLineAtOffset(20, 40);
                    stream.showText("Study material, page " + (i + 1));
                    stream.endText();
                }
            }
            document.save(bytes); pdf=bytes.toByteArray();
        }
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var images=new AtomicInteger();
        var pageTextInputs = new AtomicInteger();
        var failedImageRequests = new AtomicInteger();
        var rejectedTextBatches = new AtomicInteger();
        var textAttempts = new AtomicInteger();
        server.createContext("/file", exchange -> {
            exchange.sendResponseHeaders(200,pdf.length);
            try(var output=exchange.getResponseBody()) { output.write(pdf); }
        });
        server.createContext("/moderations", exchange -> {
            var body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            boolean image = body.contains("image_url");
            var mapper = JsonMapper.builder().build();
            var inputs = mapper.readTree(body).path("input");
            if (providerFailures && image && images.get() == 2 && failedImageRequests.getAndIncrement() == 0) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
            if (providerFailures && inputs.size() > 3 && textAttempts.getAndIncrement() == 0) {
                exchange.getResponseHeaders().add("Retry-After", "25");
                exchange.sendResponseHeaders(429, -1);
                exchange.close();
                return;
            }
            if (providerFailures && inputs.size() > 3) {
                rejectedTextBatches.incrementAndGet();
                exchange.sendResponseHeaders(413, -1);
                exchange.close();
                return;
            }
            boolean result = image && images.incrementAndGet() == 2 && flagged;
            var rows = new ArrayList<Map<String,Object>>();
            for (var input : inputs) {
                if (input.isString() && input.asString().startsWith("Study material, page ")) {
                    pageTextInputs.incrementAndGet();
                }
                boolean unsafe = result || (titleFlagged && input.isString() && input.asString().equals("Notes"));
                rows.add(Map.of("flagged", unsafe, "categories", Map.of("sexual", unsafe),
                        "category_scores", Map.of("sexual", unsafe ? .95 : 0)));
            }
            byte[] response = mapper.writeValueAsBytes(Map.of("results", rows));
            exchange.sendResponseHeaders(200,response.length);
            try(var output=exchange.getResponseBody()) { output.write(response); }
        });
        server.start();
        try {
            var base="http://127.0.0.1:"+server.getAddress().getPort();
            var assets=mock(Assets.class);
            when(assets.view(asset)).thenReturn(URI.create(base+"/file"));
            var pauses = new ArrayList<Long>();
            var worker=new ContentModeration(audit,listings,assets,mock(ApplicationEventPublisher.class),
                JsonMapper.builder().build(),"test-key",URI.create(base+"/moderations")) {
                    @Override void pauseBeforeRetry(java.time.Duration duration) {
                        pauses.add(duration.toSeconds());
                    }
                };
            if (titleFlagged) {
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> worker.validateText(List.of("Study material", "Notes"), true))
                    .isInstanceOf(com.shelf.api.common.error.DomainException.class)
                    .hasMessageContaining("disallowed content");
            } else {
                worker.validateText(List.of("Study material"), true);
            }
            worker.scan(id);
            String sampledPages = photo ? "[]" : pageCount == 200 ? "[1,51,101,150,200]" : "[1,3,5]";
            verify(audit).finish(eq(id),eq(1),eq(expected),eq(sampledPages),eq(flagged?"[3]":"[]"),anyString(),eq(titleFlagged?"Study material":null));
            assertThat(images.get()).isEqualTo(photo ? 1 : pageCount == 200 ? 5 : 3);
            assertThat(pageTextInputs.get()).isEqualTo(photo ? 0 : pageCount);
            if (providerFailures) {
                assertThat(failedImageRequests.get()).isGreaterThan(0);
                assertThat(rejectedTextBatches.get()).isEqualTo(1);
                assertThat(pauses).containsExactly(1L, 25L);
            }
        } finally { server.stop(0); }
    }
}
