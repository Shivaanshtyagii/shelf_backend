package com.shelf.api.assets.web;

import com.shelf.api.HttpTestSupport;
import com.shelf.api.assets.api.Assets.Kind;
import com.shelf.api.assets.integration.MalwareScanner;
import com.shelf.api.assets.repository.AssetRepository;
import com.shelf.api.assets.integration.PrivateStorage;
import com.shelf.api.assets.repository.DocumentRepository;
import com.shelf.api.assets.service.DocumentProcessor;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DocumentUploadHttpTest extends HttpTestSupport {
    @MockitoBean PrivateStorage storage;
    @MockitoBean MalwareScanner scanner;
    @Autowired AssetRepository assets;
    @Autowired com.shelf.api.listings.service.ListingService listingService;
    @Autowired com.shelf.api.assets.service.AssetService assetService;
    @Autowired DocumentProcessor processor;
    @Autowired DocumentRepository documents;
    private final Map<String, byte[]> objects = new HashMap<>();
    private final Map<String, PrivateStorage.Metadata> heads = new HashMap<>();
    private Browser owner;
    private UUID ownerId;

    @DynamicPropertySource
    static void configureAssets(DynamicPropertyRegistry config) {
        config.add("shelf.assets.enabled", () -> true);
        for (var key : List.of("r2-account", "r2-bucket", "r2-key-id", "r2-secret", "clamav-host")) {
            config.add("shelf.assets." + key, () -> "test");
        }
        config.add("shelf.assets.worker-enabled", () -> System.getProperty("shelf.test.worker", "false"));
    }

    @BeforeEach
    void setupStorage() throws Exception {
        var signed = member("uploader", collegeA);
        owner = signed.browser();
        ownerId = signed.id();
        when(storage.signPut(anyString(), anyString(), anyLong())).thenReturn(URI.create("https://storage.invalid/put"));
        when(storage.signPart(anyString(), anyString(), anyInt(), anyLong())).thenReturn(URI.create("https://storage.invalid/part"));
        when(storage.createMultipartUpload(anyString(), anyString())).thenReturn("upload-id");
        when(storage.headObject(anyString())).thenAnswer(i -> Optional.ofNullable(heads.get(i.<String>getArgument(0))));
        when(storage.link(anyString())).thenAnswer(i -> URI.create("https://storage.invalid/" + i.getArgument(0)));
        when(storage.downloadLink(anyString())).thenAnswer(i -> URI.create("https://storage.invalid/" + i.getArgument(0)));
        when(storage.inlineLink(anyString())).thenAnswer(i -> URI.create("https://storage.invalid/" + i.getArgument(0)));
        when(scanner.clean(any())).thenReturn(true);
        doAnswer(i -> Files.write(i.<Path>getArgument(2), objects.get(i.<String>getArgument(0))))
                .when(storage).fetch(anyString(), nullable(String.class), any());
        doAnswer(i -> objects.put(i.getArgument(0), Files.readAllBytes(i.getArgument(2))))
                .when(storage).put(anyString(), anyString(), any());
    }

    @Test
    void actualPublicationsAndProfilePhotosWaitForReviewWhenScannerIsUnavailable() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(listingService,"moderationEnabled",true);
        org.springframework.test.util.ReflectionTestUtils.setField(assetService,"moderationEnabled",true);
        try {
            var photo=UUID.randomUUID();
            var listingPhoto=UUID.randomUUID();
            for(var id:List.of(photo,listingPhoto)) {
                assertThat(assets.reserve(id,ownerId,"assets/"+id,"image/png",64,Kind.PHOTO)).isTrue();
                assets.finish(id,true);
            }
            assertThat(owner.put("/account/profile/photo",Map.of("assetId",photo,"clientFlagHint",true)).statusCode()).isEqualTo(202);
            assertThat(owner.get("/auth/me").body()).doesNotContain(photo.toString());
            db.sql("""
                insert into accounts.college_verification(member_id,code,status,method,verified_at)
                select id,college_code,'VERIFIED','DOMAIN_OTP',now() from accounts.member where id=:id
                """).param("id",ownerId).update();
            var request=new HashMap<String,Object>(Map.of("scope","CAMPUS_MARKETPLACE","title","Review sample",
                "description","Used calculator","subject","Marketplace","revision",0,"pickupLocation","Library",
                "assetId",listingPhoto,"publish",true));
            var response=owner.post("/listings",request);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            var row=JSON.readTree(response.body());
            assertThat(row.get("status").asText()).isEqualTo("PENDING");
            String id=row.get("id").asText();
            assertThat(guest.get("/published/"+id+"/file").statusCode()).isEqualTo(404);
            var reviewer=moderator();
            assertThat(reviewer.get("/moderation/queue").body()).contains(id,"PENDING_REVIEW");
            assertThat(reviewer.get("/moderation/photos").body()).contains(photo.toString());
            assertThat(reviewer.post("/moderation/listings/"+id,Map.of("revision",row.get("revision").asInt(),"outcome","APPROVED","reason","Reviewed")).statusCode()).isEqualTo(200);
            assertThat(guest.get("/published/"+id+"/file").statusCode()).isEqualTo(302);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(listingService,"moderationEnabled",false);
            org.springframework.test.util.ReflectionTestUtils.setField(assetService,"moderationEnabled",false);
        }
    }

    @Test
    void chatShowsOnlyTheCurrentProfilePhoto() throws Exception {
        var peer = member("avatar-peer", collegeA);
        var photo = UUID.randomUUID();
        assertThat(assets.reserve(photo, ownerId, "assets/" + photo, "image/png", 64, Kind.PHOTO)).isTrue();
        assets.finish(photo, true);
        assertThat(owner.put("/account/profile/photo", Map.of("assetId", photo)).statusCode()).isEqualTo(204);
        var path = "/messages/people/" + ownerId + "/photo/" + photo;
        assertThat(guest.get(path).statusCode()).isEqualTo(401);
        var profilePath = "/messages/people/" + ownerId;
        assertThat(guest.get(profilePath).statusCode()).isEqualTo(401);
        var profileResponse = peer.browser().get(profilePath);
        assertThat(profileResponse.statusCode()).isEqualTo(200);
        var profile = JSON.readTree(profileResponse.body());
        assertThat(profile.get("displayName").asText()).isEqualTo("uploader");
        assertThat(profile.get("photoAssetId").asText()).isEqualTo(photo.toString());
        assertThat(profile.has("email")).isFalse();
        assertThat(peer.browser().get(path).headers().firstValue("location"))
                .contains("https://storage.invalid/assets/" + photo);
        assertThat(peer.browser().get("/messages/people/" + peer.id() + "/photo/" + photo).statusCode()).isEqualTo(404);
        assertThat(owner.post("/messages/" + peer.id(), Map.of("body", "Hi")).statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(peer.browser().get("/messages").body()).get(0).get("photo_asset_id").asText())
                .isEqualTo(photo.toString());
        assertThat(JSON.readTree(peer.browser().get("/messages/" + ownerId).body()).get(0).get("peer_photo_asset_id").asText())
                .isEqualTo(photo.toString());
    }

    @Test
    void onlyChatParticipantsCanDownloadAnAttachment() throws Exception {
        var peer = member("chat-peer", collegeA);
        var stranger = member("chat-stranger", collegeA);
        var photo = UUID.randomUUID();
        assertThat(assets.reserve(photo, ownerId, "assets/" + photo, "image/png", 64, Kind.PHOTO)).isTrue();
        assets.finish(photo, true);
        var thread = "/messages/" + peer.id();
        assertThat(owner.post(thread, Map.of("attachment", photo, "filename", "diagram.png")).statusCode()).isEqualTo(200);
        var file = "/messages/files/" + JSON.readTree(owner.get(thread).body()).get(0).get("id").asLong();
        assertThat(stranger.browser().get(file).statusCode()).isEqualTo(404);
        assertThat(owner.get(file).statusCode()).isEqualTo(302);
        var download = peer.browser().get(file);
        assertThat(download.statusCode()).isEqualTo(302);
        assertThat(download.headers().firstValue("location")).contains("https://storage.invalid/assets/" + photo);
        assertThat(download.headers().firstValue("cache-control").orElseThrow()).contains("no-store");
    }

    @Test
    void onlyTheOwnerCanSetAndReadTheirSavedProfilePhoto() throws Exception {
        var stranger = member("other-member", collegeB).browser();
        var path = "/account/profile/photo";
        when(storage.inlineLink(anyString())).thenAnswer(i -> URI.create("https://storage.invalid/" + i.getArgument(0)));
        UUID previous = null;
        for (int i = 0; i < 2; i++) {
            var photo = UUID.randomUUID();
            assertThat(assets.reserve(photo, ownerId, "assets/" + photo, "image/png", 64, Kind.PHOTO)).isTrue();
            assets.finish(photo, true);
            var request = Map.of("assetId", photo);
            assertThat(stranger.put(path, request).statusCode()).isEqualTo(400);
            assertThat(owner.put(path, request).statusCode()).isEqualTo(204);
            assertThat(owner.put(path, request).statusCode()).isEqualTo(204);
            assertThat(JSON.readTree(owner.get("/auth/me").body()).get("photoAssetId").asText()).isEqualTo(photo.toString());
            assertThat(stranger.get(path + "/" + photo).statusCode()).isEqualTo(404);
            assertThat(owner.get(path + "/" + photo).headers().firstValue("Location")).contains("https://storage.invalid/assets/" + photo);
            if (previous != null) {
                assertThat(owner.get(path + "/" + previous).statusCode()).isEqualTo(404);
                assertThat(assets.claim(previous, ownerId, Kind.PHOTO)).isTrue();
            }
            previous = photo;
        }
    }

    @Test
    void verifiesDirectPdfThenPublishesAuthorizedOriginalAndPreview() throws Exception {
        byte[] pdf = pdf(8);
        String id = start("PDF", List.of(file("application/pdf", pdf.length)));
        String path = input(id, 1);
        assertThat(owner.post(path + "/complete", Map.of("etags", List.of())).statusCode()).isEqualTo(409);
        assertThat(owner.post(path + "/urls", null).statusCode()).isEqualTo(200);
        assertThat(owner.post(path + "/complete", Map.of("etags", List.of())).statusCode()).isEqualTo(409);
        stage(id, 1, "application/pdf", pdf);
        assertThat(complete(id, 1)).isEqualTo("UPLOADED");
        assertThat(complete(id, 1)).isEqualTo("UPLOADED");
        assertThat(view(id).get("originalUrl").isNull()).isTrue();
        var stranger = member("reader", collegeB).browser();
        assertThat(stranger.get("/documents/" + id).statusCode()).isEqualTo(404);
        assertThat(stranger.post(path + "/urls", null).statusCode()).isEqualTo(404);
        process(id);
        var ready = view(id);
        assertThat(ready.get("status").asText()).isEqualTo("READY");
        assertThat(ready.get("pageCount").asInt()).isEqualTo(8);
        assertThat(ready.get("previewPageCount").asInt()).isEqualTo(5);
        assertThat(ready.get("thumbnailUrl").asText()).endsWith("/cover.jpg");
        assertThat(ready.get("previewUrl").asText()).endsWith("/preview.pdf");
        assertThat(objects.get("documents/" + id + "/original.pdf")).isEqualTo(pdf);
        assertThat(ready.get("sha256Checksum").asText()).hasSize(64);
        verify(storage).fetch(eq("incoming/" + id + "/1"), eq("receipt-1"), any());
        db.sql("""
                insert into accounts.college_verification(member_id, code, status, method, verified_at)
                values (:member, :code, 'VERIFIED', 'DOMAIN_OTP', now())
                """).param("member", ownerId).param("code", collegeA.toString()).update();
        var published = owner.post("/listings", Map.of(
                "scope", "CAMPUS_MATERIALS", "title", "Signals", "description", "Worked examples",
                "subject", "Electronics", "materialType", "NOTES", "semester", 6,
                "branch", "  ECE  ", "assetId", id, "publish", true, "revision", 0));
        assertThat(published.statusCode()).as(published.body()).isEqualTo(200);
        var material = JSON.readTree(published.body());
        assertThat(material.get("branch").asText()).isEqualTo("ECE");
        assertThat(material.get("priceMinor").asInt()).isZero();
        var listing = UUID.fromString(material.get("id").asText());
        assertThat(stranger.get("/documents/" + id).statusCode()).isEqualTo(200);
        var classmate = member("classmate", collegeA).browser();
        assertThat(classmate.get("/documents/" + id).statusCode()).isEqualTo(200);
        var publicFile = "/published/" + listing + "/file";
        var attachment = "/listings/" + listing + "/attachment";
        assertThat(guest.get(publicFile).statusCode()).isEqualTo(302);
        assertThat(classmate.get(attachment + "?inline=true").statusCode()).isEqualTo(302);
        var campusPreview = "/campus/" + listing + "/preview";
        assertThat(classmate.get(campusPreview).headers().firstValue("Location")).contains("https://storage.invalid/documents/" + id + "/preview.pdf");
        assertThat(stranger.get(campusPreview).statusCode()).isEqualTo(302);
        db.sql("update listings.listing set price_minor = 3000 where id = :id").param("id", listing).update();
        assertThat(classmate.get("/documents/" + id).statusCode()).isEqualTo(403);
        assertThat(stranger.get("/documents/" + id).statusCode()).isEqualTo(403);
        assertThat(classmate.get("/listings/" + listing + "/attachment?inline=true").statusCode()).isEqualTo(403);
        assertThat(classmate.get(campusPreview).statusCode()).isEqualTo(302);
        assertThat(guest.get(publicFile).statusCode()).isEqualTo(403);
        assertThat(owner.get(attachment).statusCode()).isEqualTo(302);
        assertThat(owner.get(attachment + "?inline=true").statusCode()).isEqualTo(302);
        var explorePreview = "/explore/" + listing + "/preview";
        assertThat(guest.get(explorePreview).statusCode()).isEqualTo(404);
        db.sql("update listings.listing set scope = 'EXPLORE', institution_id = null, branch = null, semester = null where id = :id")
                .param("id", listing).update();
        assertThat(stranger.get("/listings/" + listing + "/attachment").statusCode()).isEqualTo(403);
        assertThat(guest.get(publicFile).statusCode()).isEqualTo(403);
        assertThat(owner.get(attachment).statusCode()).isEqualTo(302);
        assertThat(owner.get(attachment + "?inline=true").statusCode()).isEqualTo(302);
        assertThat(guest.get(explorePreview + "?cover=true").headers().firstValue("Location"))
                .contains("https://storage.invalid/documents/" + id + "/cover.jpg");
        assertThat(guest.get(explorePreview).headers().firstValue("Location"))
                .contains("https://storage.invalid/documents/" + id + "/preview.pdf");
        db.sql("update listings.listing set status = 'DRAFT' where id = :id").param("id", listing).update();
        assertThat(guest.get(explorePreview).statusCode()).isEqualTo(404);
    }

    @Test
    void verifiesEachImageAndAssemblesInDeclaredOrder() throws Exception {
        // Four red pixels per side, encoded as a lossy WebP camera page.
        var first = Base64.getDecoder().decode("UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoEAAQAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA=");
        var second = image(Color.BLUE);
        String id = start("SCANNED_IMAGES", List.of(file("image/webp", first.length), file("image/png", second.length)));
        for (int n : List.of(2, 1)) {
            assertThat(owner.post(input(id, n) + "/urls", null).statusCode()).isEqualTo(200);
            stage(id, n, n == 1 ? "image/webp" : "image/png", n == 1 ? first : second);
            assertThat(complete(id, n)).isEqualTo(n == 2 ? "UPLOADING" : "UPLOADED");
        }
        process(id);
        var view = view(id);
        assertThat(view.get("status").asText()).isEqualTo("READY");
        assertThat(view.get("pages").get(0).get("pageNumber").asInt()).isEqualTo(1);
        assertThat(objects.get("documents/" + id + "/pages/1")).isEqualTo(first);
        assertThat(objects.get("documents/" + id + "/pages/2")).isEqualTo(second);
        try (var doc = Loader.loadPDF(objects.get("documents/" + id + "/original.pdf"))) {
            var renderer = new org.apache.pdfbox.rendering.PDFRenderer(doc);
            assertThat(new Color(renderer.renderImage(0).getRGB(0, 0)).getRed()).isGreaterThan(240);
            assertThat(new Color(renderer.renderImage(1).getRGB(0, 0)).getBlue()).isGreaterThan(240);
        }
    }

    @Test
    void multipartCanResumeAndAbandonedUploadIsAborted() throws Exception {
        long chunk = 8L << 20;
        String id = start("PDF", List.of(file("application/pdf", chunk + 13)));
        String path = input(id, 1);
        var plan = JSON.readTree(owner.post(path + "/urls", null).body());
        assertThat(plan.get("multipart").asBoolean()).isTrue();
        assertThat(plan.get("targets").get(1).get("sizeBytes").asLong()).isEqualTo(13);
        assertThat(owner.post(path + "/urls", null).statusCode()).isEqualTo(200);
        verify(storage).createMultipartUpload("incoming/" + id + "/1", "application/pdf");
        assertThat(owner.post(path + "/complete", Map.of("etags", List.of("only-one"))).statusCode()).isEqualTo(400);
        var uuid = UUID.fromString(id);
        db.sql("update assets.file set created_at = now() - interval '2 days' where id = :id").param("id", uuid).update();
        db.sql("update assets.document set updated_at = now() - interval '2 days' where id = :id").param("id", uuid).update();
        assertThat(documents.cleanupCandidates()).contains(uuid);
        processor.cleanup(uuid);
        verify(storage).abortMultipartUpload("incoming/" + id + "/1", "upload-id");
        assertThat(owner.get("/documents/" + id).statusCode()).isEqualTo(404);
    }

    @Test
    void failedSigningAbortsTheNewMultipartUploadAndLeavesTheSessionRetryable() throws Exception {
        String id = start("PDF", List.of(file("application/pdf", (8L << 20) + 1)));
        String key = "incoming/" + id + "/1";
        when(storage.signPart(eq(key), anyString(), anyInt(), anyLong()))
                .thenThrow(new IOException("Signing failed")).thenReturn(URI.create("https://storage.invalid/part"));
        assertThat(owner.post(input(id, 1) + "/urls", null).statusCode()).isEqualTo(503);
        verify(storage).abortMultipartUpload(key, "upload-id");
        assertThat(view(id).get("status").asText()).isEqualTo("INITIATED");
        assertThat(owner.post(input(id, 1) + "/urls", null).statusCode()).isEqualTo(200);
    }

    @Test
    void recoversMultipartCompletionAfterStorageTimesOutAndBuildsLargeDocumentPreview() throws Exception {
        byte[] large;
        try (var doc = new PDDocument(); var output = new ByteArrayOutputStream()) {
            for (int i = 0; i < 200; i++) doc.addPage(new PDPage());
            var stream = new org.apache.pdfbox.pdmodel.common.PDStream(doc);
            try (var padding = stream.createOutputStream()) {
                var whitespace = new byte[8192];
                Arrays.fill(whitespace, (byte) ' ');
                for (int i = 0; i < 1024; i++) padding.write(whitespace);
            }
            doc.getPage(199).setContents(stream);
            doc.save(output);
            large = output.toByteArray();
        }
        assertThat(large.length).isGreaterThan(8 << 20);
        String id = start("PDF", List.of(file("application/pdf", large.length)));
        String path = input(id, 1);
        assertThat(owner.post(path + "/urls", null).statusCode()).isEqualTo(200);
        var receipts = List.of("etag-1", "etag-2");
        doAnswer(i -> {
            stage(id, 1, "application/pdf", large);
            throw new IOException("Response lost after R2 committed.");
        }).when(storage).completeMultipartUpload("incoming/" + id + "/1", "upload-id", receipts);
        assertThat(owner.post(path + "/complete", Map.of("etags", receipts)).statusCode()).isEqualTo(503);
        assertThat(owner.post(path + "/complete", Map.of("etags", receipts)).statusCode()).isEqualTo(200);
        verify(storage).completeMultipartUpload("incoming/" + id + "/1", "upload-id", receipts);
        process(id);
        var ready = view(id);
        assertThat(ready.get("pageCount").asInt()).isEqualTo(200);
        assertThat(ready.get("previewPageCount").asInt()).isEqualTo(5);
        assertThat(objects.get("documents/" + id + "/preview.pdf").length).isLessThan(large.length / 10);
        assertThat(objects.get("documents/" + id + "/original.pdf")).isEqualTo(large);
    }

    @Test
    void rejectsInvalidManifestsAndWithholdsLinksOnChecksumFailure() throws Exception {
        assertThat(owner.post("/documents", Map.of("type", "SCANNED_IMAGES", "files", List.of(file("image/svg+xml", 10))))
                .statusCode()).isEqualTo(400);
        assertThat(owner.post("/documents", Map.of("type", "PDF", "files", List.of(file("application/pdf", (256L << 20) + 1))))
                .statusCode()).isEqualTo(400);
        var pdf = pdf(1);
        String id = start("PDF", List.of(Map.of("mimeType", "application/pdf", "sizeBytes", pdf.length,
                "sha256Checksum", "0".repeat(64))));
        owner.post(input(id, 1) + "/urls", null);
        stage(id, 1, "application/pdf", pdf);
        complete(id, 1);
        process(id);
        assertThat(view(id).get("status").asText()).isEqualTo("FAILED");
        assertThat(view(id).get("previewUrl").isNull()).isTrue();
        verify(storage, never()).put(anyString(), anyString(), any());
    }

    @Test
    void legacyPdfRemainsClaimableWhileTheWorkerAddsItsPreview() throws Exception {
        byte[] pdf = pdf(2);
        UUID id = UUID.randomUUID();
        String key = "assets/" + id;
        assertThat(assets.reserve(id, ownerId, key, "application/pdf", pdf.length, Kind.PDF)).isTrue();
        objects.put(key, pdf);
        assets.finish(id, true);
        assertThat(assets.claim(id, ownerId, Kind.PDF)).isTrue();
        if (Boolean.getBoolean("shelf.test.worker")) {
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                    .until(() -> "READY".equals(view(id.toString()).get("status").asText()));
        } else {
            process(id.toString());
        }
        var ready = view(id.toString());
        assertThat(ready.get("originalUrl").asText()).endsWith(key);
        assertThat(ready.get("previewPageCount").asInt()).isEqualTo(2);
        verify(storage, never()).put(eq(key), anyString(), any());
    }

    @Test
    void cleanupOfAClaimedDocumentRemovesOnlyExpiredStagingBytes() throws Exception {
        byte[] pdf = pdf(1);
        String id = start("PDF", List.of(file("application/pdf", pdf.length)));
        owner.post(input(id, 1) + "/urls", null);
        stage(id, 1, "application/pdf", pdf);
        complete(id, 1);
        process(id);
        UUID uuid = UUID.fromString(id);
        assertThat(assets.claim(uuid, ownerId, Kind.PDF)).isTrue();
        db.sql("update assets.document set staging_expires_at = now() - interval '1 hour' where id = :id")
                .param("id", uuid).update();
        assertThat(documents.cleanupCandidates()).contains(uuid);
        processor.cleanup(uuid);
        verify(storage).delete("incoming/" + id + "/1");
        verify(storage, never()).delete(startsWith("documents/"));
        assertThat(documents.cleanupCandidates()).doesNotContain(uuid);
        assertThat(view(id).get("status").asText()).isEqualTo("READY");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void publishesCampusGalleryWithPriceAndPickupLocationAndFiltersOwnerLibrary(boolean publishImmediately) throws Exception {
        var photos = List.of(UUID.randomUUID(), UUID.randomUUID());
        for (var photo : photos) {
            assertThat(assets.reserve(photo, ownerId, "assets/" + photo, "image/jpeg", 10, Kind.PHOTO)).isTrue();
            assets.finish(photo, true);
        }
        var data = new HashMap<String, Object>(Map.of("scope", "CAMPUS_MARKETPLACE", "title", "Calculator",
                "description", "Used calculator", "subject", "Marketplace", "priceMinor", 12550, "revision", 0,
                "pickupLocation", "Main library", "assetId", photos.getFirst(), "extraPhotoIds", photos.subList(1, 2)));
        data.put("publish", publishImmediately);
        data.put("pickupPlaceId", "test-place-id");
        assertThat(owner.post("/listings", data).statusCode()).isEqualTo(403);
        db.sql("""
                insert into accounts.college_verification(member_id,code,status,method,verified_at)
                select id,college_code,'VERIFIED','DOMAIN_OTP',now() from accounts.member where id=:id
                """).param("id",ownerId).update();
        var created = owner.post("/listings", data);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(200);
        var row = JSON.readTree(created.body());
        var id = row.get("id").asText();
        if (!publishImmediately) {
            assertThat(row.get("status").asText()).isEqualTo("DRAFT");
            var path = "/listings/" + id + "/publish";
            var revision = row.get("revision").asInt();
            var request = Map.of("revision", revision);
            assertThat(member("non-owner", collegeA).browser().post(path, request).statusCode()).isEqualTo(404);
            assertThat(owner.post(path, Map.of("revision", revision + 1)).statusCode()).isEqualTo(409);
            var published = owner.post(path, request);
            assertThat(published.statusCode()).as(published.body()).isEqualTo(200);
            row = JSON.readTree(published.body());
            assertThat(row.get("id").asText()).isEqualTo(id);
            assertThat(owner.post(path, request).statusCode()).isEqualTo(409);
        }
        assertThat(row.get("status").asText()).isEqualTo("APPROVED");
        assertThat(row.get("extraPhotoCount").asInt()).isEqualTo(1);
        assertThat(owner.get("/listings/mine?drafts=true").body()).doesNotContain(id);
        assertThat(owner.get("/listings/mine?drafts=false").body()).contains(id, "Main library", "12550", "test-place-id");
        data.put("revision", row.get("revision").asInt());
        data.put("publish", true);
        data.put("title", "Scientific calculator");
        var edited = owner.put("/listings/" + id, data);
        assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
        var updated = JSON.readTree(edited.body());
        assertThat(updated.get("publishedAt")).isEqualTo(row.get("publishedAt"));
        assertThat(updated.get("status").asText()).isEqualTo("APPROVED");
        assertThat(owner.put("/listings/" + id, data).statusCode()).isEqualTo(409);
        assertThat(owner.get("/listings/mine?drafts=false&scope=CAMPUS_MARKETPLACE&title=SCIENTIFIC").body()).contains(id);
        assertThat(owner.get("/listings/mine?drafts=false&scope=EXPLORE&title=calculator").body()).doesNotContain(id);
        assertThat(JSON.readTree(owner.get("/listings/mine/counts").body()).get("published").asInt()).isEqualTo(1);
        var publishedPhoto = "/published/" + id + "/file?photo=1";
        assertThat(guest.get(publishedPhoto).statusCode()).isEqualTo(302);
        assertThat(guest.get(publishedPhoto + "&download=true").headers().firstValue("Location"))
                .contains("https://storage.invalid/assets/" + photos.get(1));
        verify(storage).downloadLink("assets/" + photos.get(1));
        var photoLink = owner.get("/listings/" + id + "/attachment?photo=1");
        assertThat(photoLink.statusCode()).isEqualTo(302);
        assertThat(photoLink.headers().firstValue("Location")).contains("https://storage.invalid/assets/" + photos.get(1));
        assertThat(member("other-campus", collegeB).browser().get("/listings/" + id + "/attachment?photo=1").statusCode())
                .isEqualTo(404);
        var path = "/listings/" + id;
        assertThat(member("other-owner", collegeA).browser().delete(path).statusCode()).isEqualTo(404);
        assertThat(owner.delete(path).statusCode()).isEqualTo(204);
        assertThat(owner.get(path).statusCode()).isEqualTo(404);
        assertThat(owner.get(path + "/attachment").statusCode()).isEqualTo(404);
        for (var photo : photos) assertThat(assets.claim(photo, ownerId, Kind.PHOTO)).isTrue();
    }

    private String start(String type, List<Map<String, Object>> files) throws Exception {
        var response = owner.post("/documents", Map.of("type", type, "files", files));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return JSON.readTree(response.body()).get("id").asText();
    }

    private void process(String id) {
        var picked = documents.claimWork();
        assertThat(picked).contains(UUID.fromString(id));
        processor.process(picked.orElseThrow());
    }

    private void stage(String id, int number, String mime, byte[] bytes) {
        var key = "incoming/" + id + "/" + number;
        heads.put(key, new PrivateStorage.Metadata(bytes.length, mime, "receipt-" + number));
        objects.put(key, bytes);
    }

    private String complete(String id, int n) throws Exception {
        var response = owner.post(input(id, n) + "/complete", Map.of("etags", List.of()));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body()).get("status").asText();
    }

    private JsonNode view(String id) throws Exception {
        var response = owner.get("/documents/" + id);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static String input(String id, int n) { return "/documents/" + id + "/uploads/" + n; }
    private static Map<String, Object> file(String mime, long bytes) { return Map.of("mimeType", mime, "sizeBytes", bytes); }

    private static byte[] pdf(int pages) throws IOException {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] image(Color color) throws IOException {
        var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 4; x++) for (int y = 0; y < 4; y++) image.setRGB(x, y, color.getRGB());
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
