package com.shelf.api.accounts.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicMemberHttpTest extends HttpTestSupport {
    @Test
    void profileActionsPersistAndMarketplaceRespectsViewerCampus() throws Exception {
        var owner = member("author", collegeA);
        var viewer = member("reader", collegeA).browser();
        var outsider = member("visitor", collegeB).browser();
        var path = "/members/" + owner.id();
        var note = listing(owner.id(), null, "EXPLORE", "APPROVED");
        var item = listing(owner.id(), collegeA, "CAMPUS_MARKETPLACE", "APPROVED");
        assertThat(viewer.get(path).body()).contains(item.toString());
        assertThat(guest.get(path).body()).doesNotContain(item.toString());
        assertThat(outsider.get(path).body()).doesNotContain(item.toString());

        var bookmark = "/notes/" + note + "/bookmark?enabled=";
        assertThat(viewer.put(path + "/follow?enabled=true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(viewer.put(bookmark + "true", Map.of()).statusCode()).isEqualTo(200);
        assertThat(viewer.put(path + "/rating", Map.of("stars", 4, "body", "Helpful notes")).statusCode()).isEqualTo(200);
        var profile = JSON.readTree(viewer.get(path).body());
        assertThat(profile.path("following").asBoolean()).isTrue();
        assertThat(profile.path("followers").asInt()).isOne();
        assertThat(profile.at("/notes/0/saved").asBoolean()).isTrue();
        assertThat(profile.at("/notes/0/saves").asInt()).isOne();
        assertThat(profile.at("/ratings/myReview/0/stars").asInt()).isEqualTo(4);
        assertThat(guest.get(path).body()).contains("Helpful notes");

        assertThat(viewer.put(path + "/rating", Map.of("stars", 5, "body", "Updated review")).statusCode()).isEqualTo(200);
        assertThat(viewer.put(path + "/follow?enabled=false", Map.of()).statusCode()).isEqualTo(200);
        assertThat(viewer.put(bookmark + "false", Map.of()).statusCode()).isEqualTo(200);
        profile = JSON.readTree(viewer.get(path).body());
        assertThat(profile.path("following").asBoolean()).isFalse();
        assertThat(profile.path("followers").asInt()).isZero();
        assertThat(profile.at("/notes/0/saves").asInt()).isZero();
        assertThat(profile.at("/ratings/distribution/0/stars").asInt()).isEqualTo(5);
        assertThat(profile.at("/ratings/distribution/0/votes").asInt()).isOne();
    }

    @Test
    void guestsSeeSharedDashboardFieldsAndApprovedPublicMaterials() throws Exception {
        var owner = member("student", collegeA);
        var path = "/members/" + owner.id();
        var approved = listing(owner.id(), null, "EXPLORE", "APPROVED");
        var draft = listing(owner.id(), null, "EXPLORE", "DRAFT");
        var campus = listing(owner.id(), collegeA, "CAMPUS_MATERIALS", "APPROVED");
        var fields = new java.util.HashMap<String,Object>(Map.of(
                "profileVersion", 0, "about", "My student bio", "course", "Physics",
                "fullName", "Private Legal Name", "contactEmail", "private@example.test"));
        assertThat(owner.browser().put("/account/profile", fields).statusCode()).isEqualTo(200);
        var response = guest.get(path);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains(approved.toString()).doesNotContain(
                "My student bio", "Physics", "Private Legal Name", "private@example.test", draft.toString(), campus.toString());
        fields.put("profileVersion", 1);
        fields.put("shareBio", true);
        fields.put("shareAcademics", true);
        assertThat(owner.browser().put("/account/profile", fields).statusCode()).isEqualTo(200);
        assertThat(guest.get(path).body()).contains("My student bio", "Physics")
                .doesNotContain("Private Legal Name", "private@example.test");
        fields.put("profileVersion", 2);
        fields.put("shareBio", false);
        fields.put("shareContactEmail", true);
        assertThat(owner.browser().put("/account/profile", fields).statusCode()).isEqualTo(200);
        assertThat(guest.get(path).body()).contains("Physics", "private@example.test").doesNotContain("My student bio");
        assertThat(guest.get("/members/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }
}
