package com.shelf.api.accounts.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicMemberHttpTest extends HttpTestSupport {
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
        assertThat(owner.browser().put("/account/profile", fields).statusCode()).isEqualTo(200);
        assertThat(guest.get(path).body()).contains("Physics").doesNotContain("My student bio");
        assertThat(guest.get("/members/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }
}
