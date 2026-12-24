package com.shelf.api.owner;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {"SHELF_OWNER_MEMBER_ID=ad9aab42-7fd7-4a28-8408-677c15bbced7",
        "SHELF_OWNER_EMAIL=owner@example.invalid"})
class OwnerAdminHttpTest extends HttpTestSupport {
    private static final UUID OWNER = UUID.fromString("ad9aab42-7fd7-4a28-8408-677c15bbced7");

    @Test
    void onlyPinnedOwnerCanEditOrRemoveAndOtherMembersKeepChatHistory() throws Exception {
        var ownerEmail = "owner@example.invalid";
        db.sql("""
                insert into accounts.member(id, email, display_name, password_hash, verified)
                values (:id, :email, 'Owner', :password, true)
                """).param("id", OWNER).param("email", ownerEmail).param("password", encoder.encode(PASSWORD)).update();
        assertThat(guest.get("/owner/access").body()).isEqualTo("{\"allowed\":false}");
        assertThat(guest.get("/owner/users").statusCode()).isEqualTo(401);

        var owner = guest;
        assertThat(owner.post("/auth/login", Map.of("email", ownerEmail, "password", PASSWORD)).statusCode()).isEqualTo(200);
        assertThat(owner.get("/owner/access").body()).isEqualTo("{\"allowed\":true}");
        var moderator = moderator();
        var seller = member("seller", collegeA);
        var other = member("other", collegeA);
        var published = listing(seller.id(), null, "EXPLORE", "APPROVED");
        var draft = listing(seller.id(), null, "EXPLORE", "DRAFT");
        var separate = listing(other.id(), null, "EXPLORE", "APPROVED");
        var sellerPath = "/owner/users/" + seller.id();
        var listingPath = "/owner/listings/" + published;
        var profile = Map.of("displayName", "Edited name", "username", "edited_" + collegeA.toString().substring(0, 8));
        var listingText = Map.of("title", "New title", "description", "Updated text");

        assertThat(moderator.get("/owner/access").body()).isEqualTo("{\"allowed\":false}");
        assertThat(moderator.get("/owner/users").statusCode()).isEqualTo(404);
        assertThat(other.browser().get("/owner/listings").statusCode()).isEqualTo(404);
        assertThat(moderator.patch(sellerPath, profile).statusCode()).isEqualTo(404);
        assertThat(moderator.delete(sellerPath).statusCode()).isEqualTo(404);
        assertThat(moderator.patch(listingPath, listingText).statusCode()).isEqualTo(404);
        assertThat(moderator.delete(listingPath).statusCode()).isEqualTo(404);

        var ownerResults = owner.get("/owner/users?q=" + seller.id());
        assertThat(ownerResults.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(JSON.readTree(ownerResults.body()).at("/items/0/id").asText()).isEqualTo(seller.id().toString());
        assertThat(owner.delete("/owner/users/" + OWNER).statusCode()).isEqualTo(409);
        assertThat(owner.patch(sellerPath, profile).statusCode()).isEqualTo(204);
        assertThat(owner.patch(listingPath, listingText).statusCode()).isEqualTo(204);
        var latest = owner.get("/owner/listings?ownerId=" + seller.id() + "&q=New%20title");
        assertThat(JSON.readTree(latest.body()).at("/items/0/title").asText()).isEqualTo("New title");
        assertThat(seller.browser().post("/messages/" + other.id(), Map.of("body", "Keep this chat")).statusCode()).isEqualTo(200);
        assertThat(owner.delete(listingPath).statusCode()).isEqualTo(204);
        assertThat(other.browser().get("/notes/" + published).statusCode()).isEqualTo(404);
        db.sql("update accounts.member set graduation_year=2026, share_bio=true, share_academics=true, share_contact_email=true where id=:id")
                .param("id", seller.id()).update();
        db.sql("update accounts.member set suspended_until=now()+interval '1 hour' where id=:id")
                .param("id", seller.id()).update();
        assertThat(seller.browser().get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(owner.delete(sellerPath).statusCode()).isEqualTo(204);
        db.sql("update accounts.member set suspended_until=null where id=:id")
                .param("id", seller.id()).update();
        assertThat(db.sql("""
                select graduation_year is null and not share_bio and not share_academics and not share_contact_email
                from accounts.member where id=:id
                """).param("id", seller.id()).query(Boolean.class).single()).isTrue();
        assertThat(other.browser().get("/members/" + seller.id()).statusCode()).isEqualTo(404);

        assertThat(seller.browser().get("/auth/me").statusCode()).isEqualTo(401);
        assertThat(other.browser().get("/messages/people/" + seller.id()).statusCode()).isEqualTo(404);
        assertThat(other.browser().get("/messages/" + seller.id()).body()).contains("Keep this chat", "Removed member");
        assertThat(other.browser().post("/messages/" + seller.id(), Map.of("body", "Do not deliver")).statusCode()).isEqualTo(404);
        assertThat(db.sql("select status from listings.listing where id=:id").param("id", draft)
                .query(String.class).single()).isEqualTo("ARCHIVED");
        assertThat(db.sql("select status from listings.listing where id=:id").param("id", separate)
                .query(String.class).single()).isEqualTo("APPROVED");
        db.sql("update accounts.member set verified = false where id=:id").param("id", OWNER).update();
        assertThat(owner.get("/owner/access").body()).isEqualTo("{\"allowed\":false}");
        db.sql("update accounts.member set verified = true, email = :email where id=:id")
                .param("id", OWNER).param("email", "changed@example.invalid").update();
        assertThat(owner.get("/owner/access").body()).isEqualTo("{\"allowed\":false}");
        assertThat(owner.get("/owner/users").statusCode()).isEqualTo(404);
        assertThat(db.sql("select count(*) from accounts.owner_audit where actor_id=:id").param("id", OWNER)
                .query(Long.class).single()).isEqualTo(4L);
    }
}
