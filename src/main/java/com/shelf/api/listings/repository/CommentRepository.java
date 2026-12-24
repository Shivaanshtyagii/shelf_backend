package com.shelf.api.listings.repository;

import com.shelf.api.common.error.DomainException;
import com.shelf.api.listings.domain.Discussion.Comment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import org.springframework.jdbc.core.RowMapper;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public class CommentRepository {
    private final JdbcClient db;
    public CommentRepository(JdbcClient db) { this.db = db; }

    public record Author(UUID id, String username, String displayName, UUID photoAssetId) {}
    private static final String PEOPLE = """
            select m.id, m.username,
                case when lower(m.display_name)=lower(m.email) then m.username else m.display_name end as display_name,
                m.photo_asset_id from accounts.member m
            """;
    private static final String COMMENTS = """
            select c.id, c.material_id, c.parent_id, c.author_id, c.content, c.mentions,
                   (select count(*) from listings.comment_like where comment_id=c.id) as likes_count,
                   exists(select 1 from listings.comment_like where comment_id=c.id and member_id=:viewer) as is_liked_by_current_user,
                   c.created_at, c.updated_at
            from listings.material_comment c where c.material_id=:material
            """;

    private static final RowMapper<Comment> COMMENT = (rs, index) -> new Comment(
            rs.getObject("id", UUID.class), rs.getObject("material_id", UUID.class),
            rs.getObject("parent_id", UUID.class), rs.getObject("author_id", UUID.class),
            rs.getString("content"), (String[]) rs.getArray("mentions").getArray(),
            rs.getLong("likes_count"), rs.getBoolean("is_liked_by_current_user"),
            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class));

    public List<Comment> comments(UUID material, UUID viewer) {
        return db.sql(COMMENTS + " order by c.created_at, c.id")
                .param("material", material).param("viewer", viewer).query(COMMENT).list();
    }

    public Comment comment(UUID material, UUID id, UUID viewer) {
        return db.sql(COMMENTS + " and c.id=:id")
                .param("material", material).param("viewer", viewer).param("id", id)
                .query(COMMENT).optional().orElseThrow(() -> DomainException.missing("Comment unavailable."));
    }

    public List<Author> people(Collection<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return db.sql(PEOPLE + " where m.id in (:ids)").param("ids", ids).query(Author.class).list();
    }

    public List<Author> suggestions(UUID material, UUID uploader, String term) {
        String prefix = term.replace("_", "!_") + "%";
        return db.sql(PEOPLE + """
                where (m.suspended_until is null or m.suspended_until <= now())
                  and (m.username like :prefix escape '!' or
                      (lower(m.display_name) <> lower(m.email) and lower(m.display_name) like :prefix escape '!'))
                order by (m.id=:uploader) desc,
                  exists(select 1 from listings.material_comment c where c.material_id=:material and c.author_id=m.id) desc,
                  (m.username=:term) desc, m.username
                limit 8
                """).param("prefix", prefix).param("term", term).param("uploader", uploader)
                .param("material", material).query(Author.class).list();
    }

    public String[] validMentions(List<String> names) {
        if (names.isEmpty()) return new String[0];
        return db.sql("""
                select username from accounts.member where username in (:names)
                  and (suspended_until is null or suspended_until <= now()) order by username
                """).param("names", names).query(String.class).list().toArray(String[]::new);
    }

    public UUID create(UUID material, UUID author, UUID parent, String content, String[] mentions) {
        if (parent != null) {
            db.sql("""
                    select id from listings.material_comment
                    where material_id=:material and id=:parent and parent_id is null for key share
                    """).param("material", material).param("parent", parent).query(UUID.class)
                    .optional().orElseThrow(() -> DomainException.badRequest("Choose a top-level comment on this material."));
        }
        UUID id = UUID.randomUUID();
        db.sql("""
                insert into listings.material_comment(id,material_id,author_id,parent_id,content,mentions)
                values (:id,:material,:author,:parent,:content,:mentions)
                """).param("id", id).param("material", material).param("author", author).param("parent", parent)
                .param("content", content).param("mentions", mentions).update();
        return id;
    }

    public void edit(UUID material, UUID id, UUID author, String content, String[] mentions) {
        int changed = db.sql("""
                update listings.material_comment set content=:content, mentions=:mentions, updated_at=now()
                where material_id=:material and id=:id and author_id=:author
                """).param("id", id).param("material", material).param("author", author)
                .param("content", content).param("mentions", mentions).update();
        if (changed == 0) throw DomainException.forbidden("Only the author can edit this comment.");
    }

    public void delete(UUID material, UUID id, UUID viewer, boolean uploader) {
        int changed = db.sql("""
                delete from listings.material_comment
                where material_id=:material and id=:id and (author_id=:viewer or :uploader)
                """).param("id", id).param("material", material).param("viewer", viewer).param("uploader", uploader).update();
        if (changed == 0) throw DomainException.forbidden("You cannot delete this comment.");
    }

    public void like(UUID material, UUID id, UUID viewer, boolean enabled) {
        db.sql("select id from listings.material_comment where material_id=:material and id=:id for key share")
                .param("material", material).param("id", id).query(UUID.class)
                .optional().orElseThrow(() -> DomainException.missing("Comment unavailable."));
        db.sql(enabled ? "insert into listings.comment_like(comment_id,member_id) values(:id,:viewer) on conflict do nothing"
                       : "delete from listings.comment_like where comment_id=:id and member_id=:viewer")
                .param("id", id).param("viewer", viewer).update();
    }
}
