package com.shelf.api.owner.repository;

import com.shelf.api.owner.api.OwnerRecords.ListingRow;
import com.shelf.api.owner.api.OwnerRecords.MemberRow;
import com.shelf.api.owner.api.OwnerRecords.Page;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class OwnerRepository {
    private final JdbcClient db;

    OwnerRepository(JdbcClient db) { this.db = db; }

    public Page<MemberRow> members(String term, long offset) {
        return Page.of(db.sql("""
                select id, username, display_name, case when disabled_at is null then email end as email,
                    disabled_at is not null as disabled
                from accounts.member
                where strpos(username, :term) > 0 or strpos(lower(display_name), :term) > 0
                    or (disabled_at is null and strpos(lower(email), :term) > 0) or cast(id as text) = :term
                order by disabled_at nulls first, created_at desc, id limit :limit offset :offset
                """).param("term", term).param("limit", Page.size() + 1).param("offset", offset)
                .query(MemberRow.class).list());
    }

    public Page<ListingRow> listings(String term, UUID owner, long offset) {
        return Page.of(db.sql("""
                select id, owner_id, title, description, status, scope from listings.listing
                where (cast(:owner as uuid) is null or owner_id = cast(:owner as uuid))
                    and (strpos(lower(title), :term) > 0 or cast(id as text) = :term)
                order by (status = 'ARCHIVED'), created_at desc, id limit :limit offset :offset
                """).param("term", term).param("owner", owner).param("limit", Page.size() + 1)
                .param("offset", offset).query(ListingRow.class).list());
    }

    public boolean editMember(UUID id, String displayName, String username) {
        return db.sql("""
                update accounts.member set display_name = :displayName, username = :username
                where id = :id and disabled_at is null
                """).param("id", id).param("displayName", displayName).param("username", username).update() == 1;
    }

    public boolean disable(UUID id) {
        // Keep existing external subject bindings and the UUID so old tokens cannot re-provision
        // the account and shared message threads/attachments still function for the other party.
        return db.sql("""
                update accounts.member
                set disabled_at = now(), verified = false, role = 'MEMBER',
                    display_name = 'Removed member', username = 'removed-' || cast(id as text),
                    email = cast(id as text) || '@removed.invalid', photo_asset_id = null,
                    password_hash = case when password_hash is null then null else 'disabled' end,
                    credential_version = credential_version + 1
                where id = :id and disabled_at is null
                """).param("id", id).update() == 1;
    }

    public boolean disabled(UUID id) {
        return db.sql("select disabled_at is not null from accounts.member where id = :id")
                .param("id", id).query(Boolean.class).optional().orElse(false);
    }

    public void scrubPrivateProfile(UUID id) {
        db.sql("delete from accounts.challenge where member_id = :id").param("id", id).update();
        db.sql("delete from accounts.college_verification where member_id = :id").param("id", id).update();
        db.sql("""
                update accounts.member set full_name = null, contact_email = null, mobile_number = null,
                    college_code = null, college_name = null, course = null, specialisation = null,
                    semester = null, study_year = null, graduation_year = null, about = null,
                    share_bio = false, share_academics = false, share_contact_email = false,
                    profile_version = profile_version + 1
                where id = :id and disabled_at is not null
                """).param("id", id).update();
        db.sql("delete from institutions.affiliation where member_id = :id").param("id", id).update();
    }

    public List<UUID> activeListingIds(UUID owner) {
        return db.sql("select id from listings.listing where owner_id = :owner and status <> 'ARCHIVED' order by id")
                .param("owner", owner).query(UUID.class).list();
    }

    public void audit(UUID actor, String action, UUID target, int affected) {
        db.sql("""
                insert into accounts.owner_audit(actor_id, action, target_id, affected_listings)
                values (:actor, :action, :target, :affected)
                """).param("actor", actor).param("action", action).param("target", target)
                .param("affected", affected).update();
    }
}
