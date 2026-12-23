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
    void cleanFirstUploadNeedsReview() throws Exception { scan(false, false, false, false, false, "PENDING_REVIEW"); }

    @Test
    void borderlineClientHintNeedsReview() throws Exception { scan(true, true, false, false, false, "PENDING_REVIEW"); }

    @Test
    void flaggedSamplePageQuarantines() throws Exception { scan(true, false, true, false, false, "QUARANTINED"); }

    @Test
    void cleanMarketplacePhotoApproves() throws Exception { scan(true, false, false, true, false, "APPROVED"); }

    @Test
    void flaggedTitleQuarantines() throws Exception { scan(true, false, false, false, true, "QUARANTINED"); }

    private void scan(boolean trusted, boolean hint, boolean flagged, boolean photo, boolean titleFlagged, String expected) throws Exception {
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
        when(audit.work(id)).thenReturn(Optional.of(Map.of("revision",1,"trusted",trusted,"signals","[{\"clientFlagHint\":"+hint+"}]")));
        byte[] pdf;
        if (photo) {
            var bytes=new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32,32,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);
            pdf=bytes.toByteArray();
        } else try(var document=new PDDocument(); var bytes=new ByteArrayOutputStream()) {
            for(int i=0;i<5;i++) document.addPage(new PDPage());
            document.save(bytes); pdf=bytes.toByteArray();
        }
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var images=new AtomicInteger();
        server.createContext("/file", exchange -> {
            exchange.sendResponseHeaders(200,pdf.length);
            try(var output=exchange.getResponseBody()) { output.write(pdf); }
        });
        server.createContext("/moderations", exchange -> {
            var body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            boolean result=body.contains("image_url") ? images.incrementAndGet()==2 && flagged : titleFlagged;
            byte[] response=("{\"results\":[{\"flagged\":"+result+",\"categories\":{\"sexual\":"+result+"},\"category_scores\":{\"sexual\":"+(result?.95:0)+"}}]}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,response.length);
            try(var output=exchange.getResponseBody()) { output.write(response); }
        });
        server.start();
        try {
            var base="http://127.0.0.1:"+server.getAddress().getPort();
            var assets=mock(Assets.class);
            when(assets.view(asset)).thenReturn(URI.create(base+"/file"));
            var worker=new ContentModeration(audit,listings,assets,mock(ApplicationEventPublisher.class),
                JsonMapper.builder().build(),"test-key",URI.create(base+"/moderations"));
            if (titleFlagged) {
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> worker.validateText("Classified sample", true))
                    .isInstanceOf(com.shelf.api.common.error.DomainException.class)
                    .hasMessageContaining("disallowed content");
            } else {
                worker.validateText("Study material", true);
            }
            worker.scan(id);
            verify(audit).finish(eq(id),eq(1),eq(expected),eq(photo?"[]":"[1,3,5]"),eq(flagged?"[3]":"[]"),anyString(),eq(titleFlagged?"Study material":null));
            assertThat(images.get()).isEqualTo(photo?1:3);
        } finally { server.stop(0); }
    }
}
