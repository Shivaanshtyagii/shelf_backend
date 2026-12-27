package com.shelf.api.pickup.web;

import com.shelf.api.HttpTestSupport;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PickupHttpTest extends HttpTestSupport {
    @Test
    void marketplaceMatchesCatalogAndTyposAndFiltersBeforePagination() throws Exception {
        var seller = member("catalog-seller", collegeA);
        var buyer = member("catalog-buyer", collegeA);
        var outsider = member("catalog-outsider", collegeB);
        var item = listing(seller.id(), collegeA, "CAMPUS_MARKETPLACE", "APPROVED");
        var other = listing(outsider.id(), collegeB, "CAMPUS_MARKETPLACE", "APPROVED");
        db.sql("""
                update listings.listing set title = 'ThinkPad T480', marketplace_item_code =
                    'electronics-appliances/laptops-computers/laptops',
                    item_condition = 'GOOD', price_minor = 250000, sale_type = 'NEGOTIABLE'
                where id in (:items)
                """).param("items", java.util.List.of(item, other)).update();

        assertThat(buyer.browser().get("/marketplace/catalog").body()).contains("Laptops & Computers");
        var path = "/campus?scope=CAMPUS_MARKETPLACE&sort=RELEVANCE";
        for (String query : java.util.List.of("thinkp", "laptpo", "electronics", "computers")) {
            var response = buyer.browser().get(path + "&q=" + query);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains(item.toString()).doesNotContain(other.toString());
        }
        var filtered = buyer.browser().get(path + "&category=Electronics%20%26%20Appliances"
                + "&condition=GOOD&saleType=NEGOTIABLE&minPrice=200000&maxPrice=300000&size=1");
        assertThat(filtered.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(filtered.body()).get("totalPages").asLong()).isEqualTo(1);
        assertThat(filtered.body()).contains(item.toString());
        assertThat(buyer.browser().get(path + "&maxPrice=100000").body()).doesNotContain(item.toString());
        assertThat(guest.get(path).statusCode()).isEqualTo(403);
    }

    @Test
    void searchAndActionsOnlyExposePublishedListingsWithinTheirAuthorizedScope() throws Exception {
        var seller = member("seller", collegeA);
        var buyer = member("buyer", collegeA);
        var outsider = member("outsider", collegeB);
        var ownNote = listing(seller.id(), collegeA, "CAMPUS_MATERIALS", "APPROVED");
        var hiddenDraft = listing(seller.id(), collegeA, "CAMPUS_MATERIALS", "DRAFT");
        var otherNote = listing(outsider.id(), collegeB, "CAMPUS_MATERIALS", "APPROVED");
        var nationwide = listing(seller.id(), null, "EXPLORE", "APPROVED");
        var goods = listing(seller.id(), collegeA, "CAMPUS_MARKETPLACE", "APPROVED");

        db.sql("update listings.listing set material_type = 'PYQ', branch = 'ECE', semester = 6 where id = :id").param("id", ownNote).update();
        assertThat(buyer.browser().get("/campus?scope=CAMPUS_MATERIALS&materialType=PYQ").body()).contains(ownNote.toString());
        assertThat(buyer.browser().get("/campus?scope=CAMPUS_MATERIALS&materialType=NOTES").body()).doesNotContain(ownNote.toString());
        db.sql("update listings.listing set branch = 'CSE', semester = 4 where id in (:ids)")
                .param("ids", java.util.List.of(otherNote, hiddenDraft)).update();
        var filtered = JSON.readTree(buyer.browser().get("/campus?scope=CAMPUS_MATERIALS&branch=ece&semester=6&materialType=PYQ").body());
        assertThat(filtered.get("items").get(0).get("id").asText()).isEqualTo(ownNote.toString());
        assertThat(filtered.get("filters").get("branches").toString()).isEqualTo("[\"ECE\"]");
        assertThat(filtered.get("filters").get("semesters").toString()).isEqualTo("[6]");
        assertThat(buyer.browser().get("/campus?scope=CAMPUS_MATERIALS&branch=ece&semester=4").body()).doesNotContain(ownNote.toString());
        db.sql("delete from institutions.affiliation where member_id = :id").param("id", buyer.id()).update();
        var publicMaterials = guest.get("/campus?scope=CAMPUS_MATERIALS&q=" + ownNote);
        assertThat(publicMaterials.statusCode()).isEqualTo(200);
        assertThat(publicMaterials.body()).contains(ownNote.toString()).doesNotContain(hiddenDraft.toString());
        var materials = "/campus?scope=CAMPUS_MATERIALS&q=pilot";
        var all = JSON.readTree(buyer.browser().get(materials + "&allColleges=true").body());
        assertThat(all.at("/filters/colleges").toString()).contains("Pilot College " + collegeA, "Pilot College " + collegeB);
        assertThat(all.get("items").toString()).contains(ownNote.toString(), otherNote.toString()).doesNotContain(hiddenDraft.toString());
        var other = JSON.readTree(buyer.browser().get(materials + "&collegeId=" + collegeB).body());
        assertThat(other.get("items").toString()).contains(otherNote.toString()).doesNotContain(ownNote.toString());
        assertThat(other.at("/filters/branches").toString()).isEqualTo("[\"CSE\"]");
        var nationalResult = guest.get("/explore?q=" + nationwide);
        assertThat(nationalResult.statusCode()).isEqualTo(200);
        assertThat(nationalResult.body()).contains(nationwide.toString()).doesNotContain(ownNote.toString());
        var campusResult = buyer.browser().get("/campus?scope=CAMPUS_MATERIALS&q=pilot");
        assertThat(campusResult.statusCode()).isEqualTo(200);
        assertThat(campusResult.body()).contains(ownNote.toString())
                .doesNotContain(otherNote.toString(), hiddenDraft.toString(), goods.toString());
        assertThat(outsider.browser().get("/listings/" + ownNote + "/attachment").statusCode()).isEqualTo(404);
        assertThat(buyer.browser().get("/moderation/queue").statusCode()).isEqualTo(403);
        assertThat(outsider.browser().post("/pickup", Map.of("listingId", goods)).statusCode()).isEqualTo(404);
        db.sql("update listings.listing set pickup_location = 'Library gate', pickup_place_id = 'ChIJgate' where id = :id").param("id", goods).update();
        var pickup = buyer.browser().post("/pickup", Map.of("listingId", goods));
        assertThat(pickup.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(pickup.body()).get("pickupLocation").asText()).isEqualTo("Library gate");
        var id = JSON.readTree(pickup.body()).get("id").asText();
        assertThat(buyer.browser().get("/pickup?peer=" + seller.id()).body()).contains(id, "Library gate", "ChIJgate");
        assertThat(buyer.browser().get("/pickup?peer=" + outsider.id()).body()).isEqualTo("[]");
        assertThat(outsider.browser().get("/pickup?peer=" + seller.id()).body()).isEqualTo("[]");
        assertThat(buyer.browser().post("/pickup/" + id, Map.of("status", "COLLECTED")).statusCode()).isEqualTo(409);
        assertThat(seller.browser().post("/pickup/" + id, Map.of("status", "ACCEPTED", "meetingLocation",
                "Library entrance", "meetingTime", "2090-01-01T06:00:00Z")).statusCode()).isEqualTo(200);
        db.sql("update accounts.member set college_code = null where id = :id").param("id", seller.id()).update();
        assertThat(seller.browser().get("/campus?scope=CAMPUS_MARKETPLACE").statusCode()).isEqualTo(200);
        db.sql("update accounts.member set college_name = null, college_code = null where id = :id").param("id", seller.id()).update();
        assertThat(seller.browser().get(materials).body()).contains(otherNote.toString());
        assertThat(seller.browser().get("/campus?scope=CAMPUS_MARKETPLACE").statusCode()).isEqualTo(409);
        assertThat(outsider.browser().get("/pickup").body()).isEqualTo("[]");
    }
}
