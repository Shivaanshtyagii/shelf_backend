package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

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
}
