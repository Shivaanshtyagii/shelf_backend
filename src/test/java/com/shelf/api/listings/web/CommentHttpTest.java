package com.shelf.api.listings.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class CommentHttpTest extends HttpTestSupport {
    @Test
    void discussionEnforcesDepthVisibilityAndOwnership() throws Exception {
        var uploader = member("uploader", collegeA);
        var reader = member("reader", collegeB);
        var other = member("third", collegeB);
        var material = listing(uploader.id(), collegeA, "CAMPUS_MATERIALS", "APPROVED");
        var path = "/notes/" + material + "/comments";
        var suggestions = JSON.readTree(reader.browser().get(path + "/suggestions").body());
        assertThat(suggestions.at("/0/id").asText()).isEqualTo(uploader.id().toString());
        String username = suggestions.at("/0/username").asText();
        assertThat(JSON.readTree(guest.get("/members/" + username).body()).get("id").asText()).isEqualTo(uploader.id().toString());
        assertThat(guest.post(path, Map.of("content", "hello")).statusCode()).isIn(401,403);
        assertThat(reader.browser().post(path, Map.of("content", "  ")).statusCode()).isEqualTo(400);
        var posted = reader.browser().post(path, Map.of("content", "Hey @" + username + ", question? @unknown"));
        assertThat(posted.statusCode()).as(posted.body()).isEqualTo(200);
        var root = JSON.readTree(posted.body());
        assertThat(root.get("mentions").size()).isEqualTo(1);
        assertThat(root.at("/mentions/0").asText()).isEqualTo(username);
        var ranked = JSON.readTree(other.browser().get(path + "/suggestions").body());
        assertThat(ranked.at("/0/id").asText()).isEqualTo(uploader.id().toString());
        assertThat(ranked.at("/1/id").asText()).isEqualTo(reader.id().toString());
        var matched = JSON.readTree(reader.browser().get(path + "/suggestions?q=thi").body());
        assertThat(matched.at("/0/id").asText()).isEqualTo(other.id().toString());
        var rootId = root.get("id").asText();
        var url = path + "/" + rootId;
        var reply = Map.of("content", "Answer", "parentId", rootId);
        var child = JSON.readTree(uploader.browser().post(path, reply).body());
        assertThat(child.get("parentId").asText()).isEqualTo(rootId);
        assertThat(reader.browser().post(path, Map.of("content", "nested", "parentId", child.get("id").asText())).statusCode()).isEqualTo(400);
        var second = "/notes/" + listing(uploader.id(), null, "EXPLORE", "APPROVED") + "/comments";
        assertThat(reader.browser().post(second, reply).statusCode()).isEqualTo(400);
        assertThat(reader.browser().put(second + "/" + rootId + "/like?enabled=true", Map.of()).statusCode()).isEqualTo(404);
        for (int i = 0; i < 2; i++) {
            var liked = JSON.readTree(other.browser().put(url + "/like?enabled=true", Map.of()).body());
            assertThat(liked.get("isLikedByCurrentUser").asBoolean()).isTrue();
            assertThat(liked.get("likesCount").asInt()).isEqualTo(1);
        }
        var discussion = JSON.readTree(guest.get(path).body());
        assertThat(discussion.at("/comments/0/isLikedByCurrentUser").asBoolean()).isFalse();
        assertThat(discussion.get("comments").size()).isEqualTo(2);
        assertThat(JSON.readTree(other.browser().put(url + "/like?enabled=false", Map.of()).body()).get("likesCount").asInt()).isZero();
        assertThat(other.browser().delete(url).statusCode()).isEqualTo(403);
        assertThat(uploader.browser().put(url, Map.of("content", "changed")).statusCode()).isEqualTo(403);
        var edit = JSON.readTree(reader.browser().put(url, Map.of("content", "fixed")).body());
        assertThat(edit.get("mentions").size()).isZero();
        assertThat(edit.get("createdAt")).isNotEqualTo(edit.get("updatedAt"));
        assertThat(uploader.browser().delete(url).statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(guest.get(path).body()).get("comments").size()).isZero();
        for (var unavailable : java.util.List.of(listing(uploader.id(), null, "EXPLORE", "DRAFT"),
                listing(uploader.id(), collegeA, "CAMPUS_MARKETPLACE", "APPROVED"))) {
            assertThat(uploader.browser().get("/notes/" + unavailable + "/comments").statusCode()).isEqualTo(404);
        }
    }
}
