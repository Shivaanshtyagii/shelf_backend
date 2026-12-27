package com.shelf.api.moderation.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModerationHttpTest extends HttpTestSupport {
    @Test
    void takedownWritesHistoryAndTheListingOwnerCanAppeal() throws Exception {
        var seller = member("appealing-seller", collegeA);
        var moderator = moderator();
        var id = listing(seller.id(), null, "EXPLORE", "APPROVED");

        assertThat(moderator.post("/moderation/listings/" + id + "/takedown",
                Map.of("reason", "Needs a rights check")).statusCode()).isEqualTo(200);
        assertThat(guest.get("/explore?q=" + id).body()).doesNotContain(id.toString());
        var history = seller.browser().get("/moderation/listings/" + id + "/history");
        assertThat(history.statusCode()).isEqualTo(200);
        var decision = JSON.readTree(history.body()).get(0);
        assertThat(decision.get("outcome").asText()).isEqualTo("ARCHIVED");

        assertThat(seller.browser().post("/moderation/decisions/" + decision.get("id").asLong() + "/appeals",
                Map.of("reason", "I wrote this resource")).statusCode()).isEqualTo(200);
        assertThat(moderator.get("/moderation/queue").body()).contains("I wrote this resource");
    }

    @Test
    void aReportedNoteReachesModeratorsAndTheReporterSeesTheOutcome() throws Exception {
        var author = member("reported-author", collegeA);
        var reader = member("report-reader", collegeB);
        var moderator = moderator();
        var id = listing(author.id(), null, "EXPLORE", "APPROVED");
        var path = "/moderation/listings/" + id + "/reports";
        var reason = Map.of("reason", "Copied from a textbook " + id);

        assertThat(guest.post(path, reason).statusCode()).isIn(401, 403);
        assertThat(reader.browser().post(path, Map.of("reason", " ")).statusCode()).isEqualTo(400);
        assertThat(reader.browser().post(path, reason).statusCode()).isEqualTo(200);
        assertThat(reader.browser().post(path, reason).statusCode()).as("one open report each").isEqualTo(409);
        assertThat(reader.browser().get("/moderation/queue").statusCode()).isEqualTo(403);

        var report = find(JSON.readTree(moderator.get("/moderation/queue").body()).get("reports"), id.toString());
        assertThat(report.get("listingScope").asText()).isEqualTo("EXPLORE");
        assertThat(report.get("listingTitle").asText()).isNotBlank();
        assertThat(moderator.post("/moderation/reports/" + report.get("id").asText(),
                Map.of("accepted", true, "reason", "Thanks, checked")).statusCode()).isEqualTo(200);

        var mine = find(JSON.readTree(reader.browser().get("/moderation/mine").body()).get("reports"), id.toString());
        assertThat(mine.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(mine.get("response").asText()).isEqualTo("Thanks, checked");
    }

    private tools.jackson.databind.JsonNode find(tools.jackson.databind.JsonNode reports, String listing) {
        for (var report : reports) if (report.get("listingId").asText().equals(listing)) return report;
        throw new AssertionError("No report for " + listing);
    }
}
