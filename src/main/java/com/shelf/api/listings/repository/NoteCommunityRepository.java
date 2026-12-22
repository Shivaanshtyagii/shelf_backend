package com.shelf.api.listings.repository;

import com.shelf.api.listings.api.Listing;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class NoteCommunityRepository {
    static final String VISIBLE_BOOKMARKS = """
            from listings.bookmark b join listings.listing l on l.id = b.listing
            where b.member = :member and l.status = 'APPROVED'
              and (l.scope = 'EXPLORE' or (l.scope = 'CAMPUS_MATERIALS' and l.institution_id = :campus))
            """;
    private final JdbcTemplate db;
    private final JdbcClient queries;

    public NoteCommunityRepository(JdbcTemplate db) {
        this.db = db;
        this.queries = JdbcClient.create(db);
    }

    public void recordView(UUID id) {
        db.update("insert into listings.note_activity(listing,views) values(?,1) on conflict(listing) do update set views=listings.note_activity.views+1",id);
    }

    public Map<String, Object> author(UUID owner, UUID listing, UUID viewer) {
        return db.queryForMap("""
            select display_name, created_at, verified, photo_asset_id,
              (select count(*) from listings.listing where owner_id=m.id and scope<>'CAMPUS_MARKETPLACE' and status='APPROVED') uploads,
              (select coalesce(sum(downloads),0) from listings.note_activity join listings.listing on listing=id where owner_id=m.id) downloads,
              (select count(*) from listings.follow where author=m.id) followers,
              exists(select 1 from listings.follow where author=m.id and follower=?) following,
              exists(select 1 from listings.bookmark where listing=? and member=?) saved
            from accounts.member m where m.id=?
            """, viewer, listing, viewer, owner);
    }

    public Optional<Map<String,Object>> publicProfile(UUID id) {
        return db.queryForList("""
            select case when lower(display_name) = lower(email) then username else display_name end as display_name,
                username, photo_asset_id, created_at,
                case when share_bio then about end as about,
                case when share_academics then college_name end as college_name,
                case when share_academics then course end as course,
                case when share_academics then specialisation end as specialisation,
                case when share_academics then study_year end as study_year,
                case when share_academics then semester end as semester,
                (select count(*) from listings.follow where author=m.id) as followers,
                (select count(*) from listings.listing where owner_id=m.id
                    and status='APPROVED' and scope='EXPLORE') as public_uploads
            from accounts.member m where id=? and (suspended_until is null or suspended_until<=now())
            """, id).stream().findFirst();
    }

    public List<Map<String,Object>> recentPublicNotes(UUID owner) {
        return db.queryForList("""
            select id, title, subject from listings.listing where owner_id=?
              and status='APPROVED' and scope='EXPLORE'
            order by published_at desc nulls last, id limit 12
            """, owner);
    }

    public Map<String, Object> file(UUID assetId) {
        return db.queryForMap("""
            select max(f.byte_size) bytes, max(d.page_count) pages from assets.file f
            left join assets.document d on d.id=f.id where f.id=?
            """, assetId);
    }

    public List<Map<String, Object>> related(Listing row) {
        return db.queryForList("""
            select id,title from listings.listing where owner_id=? and status='APPROVED' and scope=?
            and institution_id is not distinct from ? and id<>? order by published_at desc limit 6
            """,row.ownerId(), row.scope().name(), row.institutionId(), row.id());
    }

    public Map<String, Object> activity(UUID id) {
        return db.queryForMap("select coalesce(max(views),0) views,coalesce(max(downloads),0) downloads from listings.note_activity where listing=?",id);
    }

    public void recordDownload(UUID id) {
        db.update("insert into listings.note_activity(listing,downloads) values(?,1) on conflict(listing) do update set downloads=listings.note_activity.downloads+1",id);
    }

    public List<Map<String, Object>> saved(UUID member, UUID campus, int offset) {
        return queries.sql("select l.id, l.title " + VISIBLE_BOOKMARKS + """
            order by b.created_at desc, l.id limit 50 offset :offset
            """).param("member", member).param("campus", campus).param("offset", offset).query().listOfRows();
    }

    public void follow(UUID viewer, UUID author, boolean enabled) {
        db.update(enabled ? "insert into listings.follow values(?,?) on conflict do nothing" :
            "delete from listings.follow where follower=? and author=?",viewer,author);
    }

    public void bookmark(UUID member, UUID id, boolean enabled) {
        db.update(enabled ? "insert into listings.bookmark(member,listing) values(?,?) on conflict do nothing" :
            "delete from listings.bookmark where member=? and listing=?",member, id);
    }
}
