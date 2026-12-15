package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ListingHttpTest extends HttpTestSupport {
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
    void campusDraftPersistsBranchAndCanClearIt() throws Exception {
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

        var created = seller.browser().post("/listings", fields);
        assertThat(created.statusCode()).isEqualTo(200);
        var draft = JSON.readTree(created.body());
        var path = "/listings/" + draft.get("id").asText();
        assertThat(draft.get("institutionId").asText()).isEqualTo(collegeA.toString());
        assertThat(JSON.readTree(seller.browser().get(path).body()).get("branch").asText())
                .isEqualTo("Electronics and Communication Engineering");

        fields.put("revision", draft.get("revision").asInt());
        fields.put("branch", "");
        var edited = seller.browser().put(path, fields);
        assertThat(edited.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(edited.body()).get("branch").isNull()).isTrue();
    }
}
