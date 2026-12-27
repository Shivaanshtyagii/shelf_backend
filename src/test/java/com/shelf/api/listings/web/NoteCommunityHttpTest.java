package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NoteCommunityHttpTest extends HttpTestSupport {
    @Test
    void searchDeliveryAndPrivateFiles() throws Exception {
        var sender = member("chatwriter", collegeA);
        var recipient = member("chatpeer" + collegeA.toString().substring(0,8), collegeA);
        var other = member("other", collegeB);
        var person = JSON.readTree(sender.browser().get("/messages/people?q=chatpeer" + collegeA.toString().substring(0,8)).body()).get(0);
        assertThat(person.has("email")).isFalse();
        var handle = person.get("username").asText();
        assertThat(sender.browser().get("/messages/people?q=@" + handle).body()).contains(recipient.id().toString());
        assertThat(recipient.browser().get("/messages/people?q=@" + handle).body()).isEqualTo("[]");
        var asset = java.util.UUID.randomUUID();
        db.sql("""
                insert into assets.file(id,owner_id,storage_key,media_type,byte_size,kind,state)
                values (:id,:owner,:key,'image/png',23,'PHOTO','CLEAN')
                """).param("id", asset).param("owner", sender.id()).param("key", asset.toString()).update();
        var path = "/messages/" + recipient.id();
        var file = Map.of("attachment", asset, "filename", "notes.png");
        assertThat(other.browser().post(path, file).statusCode()).isEqualTo(400);
        assertThat(sender.browser().post(path, file).statusCode()).isEqualTo(200);
        assertThat(sender.browser().post(path, file).statusCode()).isEqualTo(400);
        var entry = JSON.readTree(sender.browser().get(path).body()).get(0);
        assertThat(entry.get("filename").asText()).isEqualTo("notes.png");
        assertThat(entry.get("delivered").asBoolean()).isFalse();
        long id = entry.get("id").asLong();
        assertThat(other.browser().get("/messages/files/" + id).statusCode()).isEqualTo(404);
        var receipt = "/messages/delivered";
        assertThat(other.browser().post(receipt, Map.of("ids", java.util.List.of(id))).statusCode()).isEqualTo(200);
        assertThat(sender.browser().get(path).body()).contains("\"delivered\":false");
        assertThat(recipient.browser().post(receipt, Map.of("ids", java.util.List.of(id))).statusCode()).isEqualTo(200);
        assertThat(sender.browser().get(path).body()).contains("\"delivered\":true", "\"unread\":true");
        recipient.browser().post("/messages/" + sender.id() + "/read?through=" + id, Map.of());
        assertThat(sender.browser().get(path).body()).contains("\"delivered\":true", "\"unread\":false");
    }

    @Test
    void likesPersistPerViewerAndDiscoveryShowsRealMetrics() throws Exception {
        var author = member("like-author", collegeA);
        var reader = member("like-reader", collegeB);
        var id = listing(author.id(), null, "EXPLORE", "APPROVED");
        var path = "/notes/" + id;
        var search = "/explore?q=" + id;
        for (int i = 0; i < 2; i++) {
            var result = reader.browser().put(path + "/like?enabled=true", Map.of());
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(result.body()).get("likes").asInt()).isEqualTo(1);
        }
        reader.browser().put(path + "/rating", Map.of("stars", 4, "body", "Useful"));
        var metrics = JSON.readTree(reader.browser().get(search).body()).at("/items/0/metrics");
        assertThat(metrics.get("liked").asBoolean()).isTrue();
        assertThat(metrics.get("rating").asDouble()).isEqualTo(4);
        assertThat(metrics.get("reviews").asInt()).isEqualTo(1);
        var publicMetrics = JSON.readTree(guest.get(search).body()).at("/items/0/metrics");
        assertThat(publicMetrics.get("liked").asBoolean()).isFalse();
        assertThat(publicMetrics.get("likes").asInt()).isEqualTo(1);
        assertActivity(reader.browser(), path, 1, true);
        assertActivity(author.browser(), path, 1, false);
        assertActivity(guest, path, 1, false);
        reader.browser().put(path + "/like?enabled=false", Map.of());
        assertThat(JSON.readTree(guest.get(search).body()).at("/items/0/metrics/likes").asInt()).isZero();
        assertActivity(reader.browser(), path, 0, false);
    }

    private void assertActivity(Browser viewer, String path, int likes, boolean liked) throws Exception {
        var activity = JSON.readTree(viewer.get(path).body()).get("activity");
        assertThat(activity.get("likes").asInt()).isEqualTo(likes);
        assertThat(activity.get("liked").asBoolean()).isEqualTo(liked);
        assertThat(activity.has("views")).isTrue();
        assertThat(activity.has("downloads")).isTrue();
    }

    @Test
    void noteInteractionsRespectVisibilityAndPrivateRecipients() throws Exception {
        var author = member("note-author", collegeA);
        var reader = member("note-reader", collegeA);
        var outsider = member("note-outsider", collegeB);
        var id = listing(author.id(), collegeA, "CAMPUS_MATERIALS", "APPROVED");
        var path = "/notes/" + id;
        assertThat(outsider.browser().get(path).statusCode()).isEqualTo(200);
        assertThat(reader.browser().put(path + "/follow?enabled=true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(reader.browser().put(path + "/rating", Map.of("stars", 4, "body", "Helpful")).statusCode()).isEqualTo(200);
        assertThat(reader.browser().put(path + "/bookmark?enabled=true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(reader.browser().get("/saved-notes").body()).contains(id.toString(), "\"scope\":\"CAMPUS_MATERIALS\"");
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
