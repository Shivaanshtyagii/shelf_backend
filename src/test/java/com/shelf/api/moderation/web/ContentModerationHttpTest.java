package com.shelf.api.moderation.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class ContentModerationHttpTest extends HttpTestSupport {
    @org.springframework.beans.factory.annotation.Autowired
    com.shelf.api.listings.repository.ContentModerationRepository checks;

    @Test
    void preflightRejectsExplicitDetailsAndAcceptsCourseNames() throws Exception {
        var browser = member("upload-preflight", collegeA).browser();
        assertThat(browser.post("/listings/check-text", Map.of("title","Unit XXX", "description","Sex education"))
            .statusCode()).isEqualTo(204);
        for (var field : java.util.List.of("title", "description")) {
            var body = new java.util.HashMap<>(Map.of("title","Study notes", "description","Physics"));
            body.put(field, "sexxxxxx");
            assertThat(browser.post("/listings/check-text", body).statusCode()).isEqualTo(400);
        }
    }

    @Test
    void replacingAttachmentClearsOldHintsAndLateResultsCannotOverrideReview() throws Exception {
        var owner = member("replacement-owner", collegeA);
        listing(owner.id(), null, "EXPLORE", "APPROVED");
        var id = listing(owner.id(), null, "EXPLORE", "PENDING");
        checks.enqueue(id, 1, true, "[{\"clientFlagHint\":true}]");
        checks.enqueue(id, 1, true, "[]");
        assertThat(checks.work(id).orElseThrow().get("signals").toString()).contains("clientFlagHint");
        checks.clearClientSignals(id);
        checks.enqueue(id, 1, true, "[]");
        assertThat(checks.work(id).orElseThrow()).containsEntry("signals", "[]").containsEntry("trusted", true);
        assertThat(owner.browser().get("/listings/mine?drafts=false").body()).contains("\"scanInProgress\":true");
        checks.finish(id, 2, "APPROVED", "[]", "[]", "[]", null);
        assertThat(checks.work(id)).isPresent();
        checks.manual(id, "REJECTED");
        checks.finish(id, 1, "APPROVED", "[]", "[]", "[]", null);
        assertThat(db.sql("select moderation_status from listings.content_moderation where listing_id=:id")
            .param("id",id).query(String.class).single()).isEqualTo("REJECTED");
        assertThat(guest.get("/explore").body()).doesNotContain(id.toString());
    }

    @Test
    void explicitListingMetadataIsRejectedBeforeCreatingADraft() throws Exception {
        var owner = member("explicit-title", collegeA);
        for (String field : java.util.List.of("title", "description", "subject")) {
            var input = new java.util.HashMap<String,Object>(Map.of(
                "scope", "EXPLORE", "title", "Study notes", "description", "Practice exercises",
                "subject", "Physics", "materialType", "NOTES", "revision", 0, "publish", false));
            input.put(field, "Porn");
            var response = owner.browser().post("/listings", input);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        }
        assertThat(owner.browser().get("/listings/mine").body()).doesNotContain("Porn");
        assertThat(db.sql("select count(*) from listings.listing where owner_id=:id")
                .param("id", owner.id()).query(Long.class).single()).isZero();
    }

    @Test
    void quarantinedAndPendingListingsAreHiddenAndAppearInModeratorQueue() throws Exception {
        var owner = member("scanner-owner", collegeA);
        var pending = listing(owner.id(), null, "EXPLORE", "PENDING");
        var flagged = listing(owner.id(), null, "EXPLORE", "PENDING");
        db.sql("""
            insert into listings.content_moderation(listing_id,revision,moderation_status,moderation_provider,
                scanner_version,sampled_pages,flagged_page_numbers,flag_reasons)
            values (:id,1,:status,'OPENAI_OMNI','omni-moderation-latest','[1,3,5]','[3]','["sexual"]')
            """).param("id",flagged).param("status","QUARANTINED").update();
        db.sql("""
            insert into listings.content_moderation(listing_id,revision,moderation_status,moderation_provider,scanner_version)
            values (:id,1,'PENDING_REVIEW','NSFWJS_CLIENT','omni-moderation-latest')
            """).param("id",pending).update();
        assertThat(guest.get("/explore").body()).doesNotContain(pending.toString(),flagged.toString());
        assertThat(guest.get("/published/"+flagged+"/file").statusCode()).isEqualTo(404);
        assertThat(guest.get("/published/"+pending+"/file").statusCode()).isEqualTo(404);
        assertThat(moderator().get("/moderation/queue").body()).contains(pending.toString(),flagged.toString(),"QUARANTINED","PENDING_REVIEW","sexual");
    }

    @Test
    void queuedPhotoIsPrivateUntilModeratorApproves() throws Exception {
        var owner=member("photo-owner",collegeA);
        var asset=UUID.randomUUID();
        db.sql("""
            insert into assets.file(id,owner_id,storage_key,media_type,byte_size,kind,state,claimed)
            values (:id,:owner,:key,'image/png',23,'PHOTO','CLEAN',true)
            """).param("id",asset).param("owner",owner.id()).param("key",asset.toString()).update();
        db.sql("""
            insert into assets.photo_moderation(asset_id,owner_id,moderation_status,client_hint)
            values (:id,:owner,'QUARANTINED',true)
            """).param("id",asset).param("owner",owner.id()).update();
        assertThat(guest.get("/members/"+owner.id()).body()).doesNotContain(asset.toString());
        assertThat(owner.browser().get("/moderation/photos").statusCode()).isEqualTo(403);
        var reviewer=moderator();
        assertThat(reviewer.get("/moderation/photos").body()).contains(asset.toString(),"QUARANTINED");
        assertThat(reviewer.post("/moderation/photos/"+asset,Map.of("accepted",true,"reason","Reviewed photo")).statusCode()).isEqualTo(200);
        assertThat(db.sql("select photo_asset_id from accounts.member where id=:id").param("id",owner.id()).query(UUID.class).single()).isEqualTo(asset);
        assertThat(reviewer.get("/moderation/photos").body()).doesNotContain(asset.toString());
    }
}
