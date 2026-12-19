package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NoteCommunityHttpTest extends HttpTestSupport {
    @Test
    void noteInteractionsRespectVisibilityAndPrivateRecipients() throws Exception {
        var author = member("note-author", collegeA);
        var reader = member("note-reader", collegeA);
        var outsider = member("note-outsider", collegeB);
        var id = listing(author.id(), collegeA, "CAMPUS_MATERIALS", "APPROVED");
        var path = "/notes/" + id;
        assertThat(outsider.browser().get(path).statusCode()).isEqualTo(404);
        assertThat(reader.browser().put(path + "/follow?enabled=true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(reader.browser().put(path + "/rating", Map.of("stars", 4, "body", "Helpful")).statusCode()).isEqualTo(200);
        assertThat(reader.browser().put(path + "/bookmark?enabled=true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(reader.browser().get("/saved-notes").body()).contains(id.toString());
        assertThat(outsider.browser().get("/saved-notes").body()).doesNotContain(id.toString());
        assertThat(reader.browser().put(path + "/rating", Map.of("stars", 5, "body", "Helpful update")).statusCode()).isEqualTo(200);
        assertThat(author.browser().put(path + "/rating", Map.of("stars", 5, "body", "Mine")).statusCode()).isEqualTo(400);
        var detail = reader.browser().get(path + "?opened=true");
        assertThat(detail.statusCode()).as(detail.body()).isEqualTo(200);
        assertThat(detail.body()).contains("Helpful");
        assertThat(JSON.readTree(detail.body()).at("/author/followers").asInt()).isEqualTo(1);
        assertThat(reader.browser().post("/messages/" + author.id(), Map.of("body", "Question on page two")).statusCode()).isEqualTo(200);
        var counts = JSON.readTree(reader.browser().get("/listings/mine/counts").body());
        assertThat(counts.get("saved").asInt()).isEqualTo(1);
        assertThat(counts.get("following").asInt()).isEqualTo(1);
        assertThat(JSON.readTree(author.browser().get("/listings/mine/counts").body()).get("followers").asInt()).isEqualTo(1);
        assertThat(author.browser().get("/messages/unread").body()).isEqualTo("1");
        var inbox = JSON.readTree(author.browser().get("/messages").body()).get(0);
        assertThat(inbox.get("unread_count").asInt()).isEqualTo(1);
        var read = "/messages/" + reader.id() + "/read?through=" + inbox.get("id").asLong();
        assertThat(reader.browser().post("/messages/" + author.id(), Map.of("body", "A newer question")).statusCode()).isEqualTo(200);
        assertThat(outsider.browser().post(read, Map.of()).statusCode()).isEqualTo(200);
        assertThat(author.browser().get("/messages/unread").body()).isEqualTo("2");
        assertThat(author.browser().post(read, Map.of()).statusCode()).isEqualTo(200);
        assertThat(author.browser().post(read, Map.of()).statusCode()).isEqualTo(200);
        assertThat(author.browser().get("/messages/unread").body()).isEqualTo("1");
        var latest = JSON.readTree(author.browser().get("/messages").body()).get(0);
        assertThat(latest.get("unread_count").asInt()).isEqualTo(1);
        assertThat(author.browser().post("/messages/" + reader.id() + "/read?through=" + latest.get("id").asLong(), Map.of())
                .statusCode()).isEqualTo(200);
        assertThat(author.browser().get("/messages/unread").body()).isEqualTo("0");
        assertThat(author.browser().get("/messages/" + reader.id()).body()).contains("Question on page two");
        assertThat(outsider.browser().get("/messages/" + reader.id()).body()).doesNotContain("Question on page two");
        assertThat(author.browser().post("/messages/" + reader.id(), Map.of("body", "Read the appendix")).statusCode()).isEqualTo(200);
        assertThat(reader.browser().get("/messages/" + author.id()).body()).contains("Read the appendix");
        assertThat(JSON.readTree(detail.body()).at("/distribution/0/votes").asInt()).isEqualTo(1);
        assertThat(author.browser().get("/messages").body()).contains("Read the appendix");
        assertThat(outsider.browser().get("/messages").body()).doesNotContain("Question on page two");
    }

}
