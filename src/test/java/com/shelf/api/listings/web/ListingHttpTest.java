package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ListingHttpTest extends HttpTestSupport {
    @Test
    void exploreFiltersUseAllPublishedPagesAndSearchAcrossFields() throws Exception {
        var owner = member("exam-discovery", collegeA);
        for (var topic : java.util.List.of("Waves", "Optics", "DraftOnly")) {
            var id = listing(owner.id(), null, "EXPLORE", topic.equals("DraftOnly") ? "DRAFT" : "APPROVED");
            db.sql("""
                    update listings.listing set exam_name='Entrance Test', subject='Physics',
                        topics=array[:topic,'Shared Topic'], material_type='PYQ', title='Revision', description='Workbook'
                    where id=:id
                    """).param("topic", topic).param("id", id).update();
        }
        var page = JSON.readTree(guest.get("/explore?exam=entrance+test&size=1").body());
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        var filters = page.get("exploreFilters");
        assertThat(filters.get("subjects").toString()).isEqualTo("[\"Physics\"]");
        assertThat(filters.get("topics").size()).isEqualTo(3);
        assertThat(filters.toString()).contains("Waves", "Optics", "Entrance Test").doesNotContain("DraftOnly");
        var match = guest.get("/explore?q=entrance+physics+optics+revision+workbook+PYQs&sort=PRICE_LOW");
        assertThat(JSON.readTree(match.body()).get("items").size()).isEqualTo(1);
        var exact = guest.get("/explore?exam=Entrance+Test&subject=physics&topic=WAVES");
        assertThat(JSON.readTree(exact.body()).get("items").size()).isEqualTo(1);
        var empty = JSON.readTree(guest.get("/explore?exam=Entrance+Test&subject=history&topic=Waves").body());
        assertThat(empty.get("items").size()).isZero();
        assertThat(empty.get("exploreFilters").get("topics").size()).isZero();
    }

    @Test
    void heroExamGroupsMatchOnlyTheirExamFamilies() throws Exception {
        var owner = member("hero-exams", collegeA);
        for (var exam : java.util.List.of("JEE Main", "JEE Advanced", "NEET UG", "CAT", "GATE", "UPSC CSE", "SSC CGL", "WBJEE")) {
            var id = listing(owner.id(), null, "EXPLORE", "APPROVED");
            db.sql("update listings.listing set exam_name=:exam, topics=array['Practice'] where id=:id")
                    .param("exam", exam).param("id", id).update();
        }
        assertThat(JSON.readTree(guest.get("/explore?examGroup=JEE").body()).get("items").size()).isEqualTo(2);
        assertThat(JSON.readTree(guest.get("/explore?examGroup=NEET").body()).get("items").size()).isEqualTo(1);
        assertThat(JSON.readTree(guest.get("/explore?examGroup=CAT").body()).get("items").size()).isEqualTo(1);
        assertThat(JSON.readTree(guest.get("/explore?examGroup=GATE").body()).get("items").size()).isEqualTo(1);
        assertThat(JSON.readTree(guest.get("/explore?examGroup=UPSC").body()).get("items").size()).isEqualTo(1);
        assertThat(JSON.readTree(guest.get("/explore?examGroup=SSC").body()).get("items").size()).isEqualTo(1);
        assertThat(guest.get("/explore?examGroup=INVALID").statusCode()).isEqualTo(400);
        var filters = JSON.readTree(guest.get("/explore?examGroup=JEE").body()).get("exploreFilters");
        assertThat(filters.get("exams").size()).isEqualTo(2);
    }

    @Test
    void exploreExamTopicsRoundTripAndValidate() throws Exception {
        var owner = member("exam-seller", collegeA).browser();
        var fields = new HashMap<String, Object>(Map.of("scope", "EXPLORE", "title", "Revision",
                "subject", "Physics", "description", "Practice problems", "materialType", "NOTES",
                "revision", 0, "examName", " JEE Main "));
        assertThat(owner.post("/listings", fields).statusCode()).isEqualTo(400);
        fields.put("topics", java.util.List.of(" "));
        assertThat(owner.post("/listings", fields).statusCode()).isEqualTo(400);
        fields.put("topics", java.util.List.of(" Mechanics ", "Optics", "Mechanics"));
        var created = owner.post("/listings", fields);
        assertThat(created.statusCode()).isEqualTo(200);
        var draft = JSON.readTree(created.body());
        var path = "/listings/" + draft.get("id").asText();
        var saved = JSON.readTree(owner.get(path).body());
        assertThat(saved.get("examName").asText()).isEqualTo("JEE Main");
        assertThat(saved.get("topics").size()).isEqualTo(2);
        assertThat(saved.get("topics").get(0).asText()).isEqualTo("Mechanics");
        assertThat(owner.get("/listings/mine?drafts=true").body()).contains("JEE Main", "Optics");
        fields.put("revision", saved.get("revision").asInt());
        fields.put("subject", "Custom subject");
        fields.put("topics", java.util.List.of("Custom topic"));
        assertThat(owner.put(path, fields).statusCode()).isEqualTo(200);
        assertThat(owner.get(path).body()).contains("Custom topic", "Custom subject").doesNotContain("Optics");
        fields.remove("examName");
        fields.remove("topics");
        fields.put("revision", JSON.readTree(owner.get(path).body()).get("revision").asInt());
        assertThat(owner.put(path, fields).statusCode()).isEqualTo(200);
        assertThat(owner.get(path).body()).contains("JEE Main", "Custom topic");
        fields.put("revision", 0);
        for (var type : java.util.List.of("MID_SEM", "END_SEM")) {
            fields.put("materialType", type);
            assertThat(owner.post("/listings", fields).statusCode()).isEqualTo(400);
        }
    }

    @Test
    void disabledAssetsAndPaymentsCannotBeBypassedThroughPublishing() throws Exception {
        var seller = member("draft-seller", collegeA);
        var created = seller.browser().post("/listings", Map.of("scope", "EXPLORE", "title", "Linear algebra",
                "materialType", "CHEATSHEET", "subject", "Math", "description", "Worked examples", "priceMinor", 1500, "revision", 0));
        assertThat(created.statusCode()).isEqualTo(200);
        var draft = JSON.readTree(created.body());
        assertThat(draft.get("materialType").asText()).isEqualTo("CHEATSHEET");
        assertThat(draft.get("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.get("priceMinor").asInt()).isEqualTo(1500);
        var id = draft.get("id").asText();
        assertThat(seller.browser().post("/listings/" + id + "/publish", Map.of("revision", 1)).statusCode()).isEqualTo(400);
        assertThat(seller.browser().get("/listings/mine?drafts=true").body()).contains(id);
        assertThat(seller.browser().post("/listings/" + id + "/submit", Map.of("revision", 1)).statusCode()).isEqualTo(503);
        assertThat(seller.browser().post("/commerce/checkout", null).statusCode()).isEqualTo(503);
        assertThat(guest.get("/capabilities").body()).contains("\"assets\":false", "\"digitalCommerce\":false");
        assertThat(guest.get("/explore?q=Linear+algebra").body()).doesNotContain(id);
    }

    @Test
    void customMaterialTypePersistsAndDiscoveryCountsFilteredPages() throws Exception {
        var seller = member("custom-material-seller", collegeA);
        var fields = new HashMap<String, Object>(Map.of("scope", "EXPLORE", "title", "Custom material",
                "materialType", "OTHER", "subject", "Circuits", "description", "Reference material", "revision", 0));
        assertThat(seller.browser().post("/listings", fields).statusCode()).isEqualTo(400);
        fields.put("customMaterialType", "  Formula sheet  ");
        var created = seller.browser().post("/listings", fields);
        assertThat(created.statusCode()).isEqualTo(200);
        var draft = JSON.readTree(created.body());
        var id = draft.get("id").asText();
        var persisted = JSON.readTree(seller.browser().get("/listings/" + id).body());
        assertThat(persisted.get("customMaterialType").asText()).isEqualTo("Formula sheet");

        var subject = "pagination-" + id;
        db.sql("update listings.listing set status = 'APPROVED', subject = :subject where id = cast(:id as uuid)")
                .param("subject", subject).param("id", id).update();
        var second = listing(seller.id(), null, "EXPLORE", "APPROVED");
        db.sql("update listings.listing set subject = :subject where id = :id")
                .param("subject", subject).param("id", second).update();
        var page = JSON.readTree(guest.get("/explore?subject=" + subject + "&size=1&page=1").body());
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page.get("items").size()).isEqualTo(1);
        assertThat(page.get("hasNext").asBoolean()).isFalse();
    }

    @Test
    void campusMaterialsRequireVerificationAndCompleteDetails() throws Exception {
        var seller = member("branch-seller", collegeA);
        var fields = new HashMap<String, Object>(Map.of(
                "scope", "CAMPUS_MATERIALS", "title", "Signals", "subject", "Electronics",
                "description", "Worked examples", "materialType", "NOTES",
                "branch", "  Electronics and Communication Engineering  ", "revision", 0));
        assertThat(seller.browser().post("/listings", fields).statusCode()).isEqualTo(403);
        db.sql("""
                insert into accounts.college_verification(member_id, code, status, method, verified_at)
                values (:member, :code, 'VERIFIED', 'DOMAIN_OTP', now())
                """).param("member", seller.id()).param("code", collegeA.toString()).update();

        var missingSemester = seller.browser().post("/listings", fields);
        assertThat(missingSemester.statusCode()).isEqualTo(400);
        assertThat(missingSemester.body()).contains("semester");
        fields.put("semester", 6);
        var missingAttachment = seller.browser().post("/listings", fields);
        assertThat(missingAttachment.statusCode()).isEqualTo(400);
        assertThat(missingAttachment.body()).contains("Attach");
        fields.put("branch", "  ");
        assertThat(seller.browser().post("/listings", fields).body()).contains("Enter a branch");
    }
}
