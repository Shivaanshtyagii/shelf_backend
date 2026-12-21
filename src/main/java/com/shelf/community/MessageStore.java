package com.shelf.community;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

public class MessageStore implements Messaging {
    private final JdbcTemplate db;
    public MessageStore(JdbcTemplate db) { this.db = db; }
    public List<Map<String,Object>> people(UUID viewer, String query) {
        String term = query.strip().replaceFirst("^@", "").toLowerCase(Locale.ROOT);
        if (term.length() < 2 || term.length() > 80) return List.of();
        String prefix = term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return db.queryForList("""
            select id, display_name, username, photo_asset_id from accounts.member
            where id <> ? and disabled_at is null and (username like ? escape '!' or lower(display_name) like ? escape '!')
            order by (username = ?) desc, lower(display_name), username limit 10
            """, viewer, prefix, prefix, term);
    }

    public Person person(UUID peer) {
        return db.query("""
            select id, display_name, username, photo_asset_id from accounts.member where id=? and disabled_at is null
            """, (row, index) -> new Person(row.getObject("id", UUID.class), row.getString("display_name"),
                row.getString("username"), row.getObject("photo_asset_id", UUID.class)), peer)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Member unavailable."));
    }

    public void requirePhoto(UUID peer, UUID asset) {
        if (!Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from accounts.member where id=? and disabled_at is null and photo_asset_id=?)
            """, Boolean.class, peer, asset))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile photo unavailable.");
        }
    }

    public void send(UUID sender, UUID recipient, Draft draft) {
        String text = Objects.toString(draft.body(), "").strip();
        if (sender.equals(recipient) || text.length() > 2000 || (text.isBlank() && draft.attachment() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid message.");
        if (draft.attachment() == null) {
            if (db.update("insert into listings.direct_message(sender,recipient,body) select ?,id,? from accounts.member where id=? and disabled_at is null",
                    sender, text, recipient) == 0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipient unavailable.");
            return;
        }
        String filename = Objects.toString(draft.filename(), "").strip();
        if (filename.isBlank() || filename.length() > 180 || filename.chars().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid filename.");
        // Keep the claim and insert atomic even when messaging runs as a separate process.
        int inserted = db.update("""
            with claimed as (
                update assets.file set claimed=true
                where id=? and owner_id=? and state='CLEAN' and not claimed
                    and exists(select 1 from accounts.member where id=? and disabled_at is null)
                returning id
            )
            insert into listings.direct_message(sender,recipient,body,attachment,filename)
            select ?,?,?,id,? from claimed
            """, draft.attachment(), sender, recipient, sender, recipient, text, filename);
        if (inserted == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attachment unavailable.");
    }

    public UUID file(UUID viewer, long id) {
        return db.queryForList("""
            select attachment from listings.direct_message
            where id=? and attachment is not null and (sender=? or recipient=?)
            """, UUID.class, id, viewer, viewer).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment unavailable."));
    }

    public void delivered(UUID viewer, List<Long> ids) {
        if (ids.isEmpty() || ids.size() > 50) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.update("""
            update listings.direct_message d set delivered=true
            from listings.direct_message latest
            where latest.id = any(?) and latest.recipient=? and d.recipient=latest.recipient
              and d.sender=latest.sender and d.id<=latest.id and d.unread and d.delivered is not true
            """, ids.toArray(Long[]::new), viewer);
    }

    public long unread(UUID viewer) {
        return db.queryForObject("select count(*) from listings.direct_message where recipient=? and unread", Long.class, viewer);
    }

    public void read(UUID viewer, UUID peer, long through) {
        db.update("update listings.direct_message set unread=false, delivered=true where recipient=? and sender=? and unread and id<=?",
                viewer, peer, through);
    }

    public List<Map<String,Object>> inbox(UUID viewer, int offset) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid inbox offset.");
        return db.queryForList("""
            with latest as (
                select peer, max(id) id, max(id) filter (where pending) delivery_id from (
                    select id, recipient peer, false pending from listings.direct_message where sender=?
                    union all
                    select id, sender peer, unread and delivered is not true pending from listings.direct_message where recipient=?
                ) messages
                group by peer
                order by max(id) desc limit 50 offset ?
            )
            select d.id, latest.peer, latest.delivery_id, d.body, d.sent_at, m.display_name, m.photo_asset_id, d.filename,
                   d.sender<>latest.peer outgoing, d.delivered, d.unread,
                   (select count(*) from listings.direct_message
                    where recipient=? and sender=latest.peer and unread) unread_count
            from latest join listings.direct_message d on d.id=latest.id
            join accounts.member m on m.id=latest.peer
            order by d.id desc
            """, viewer, viewer, offset, viewer);
    }

    public List<Map<String,Object>> conversation(UUID viewer, UUID peer, long before) {
        return db.queryForList("""
            select d.id, d.body, d.sent_at, d.sender=? outgoing, d.delivered, d.unread, d.filename, m.display_name, p.display_name peer_name, p.photo_asset_id peer_photo_asset_id
            from (
                (select id, body, sent_at, sender, delivered, unread, filename from listings.direct_message
                 where sender=? and recipient=? and id < ? order by id desc limit 50)
                union all
                (select id, body, sent_at, sender, delivered, unread, filename from listings.direct_message
                 where sender=? and recipient=? and id < ? order by id desc limit 50)
            ) d
            join accounts.member m on m.id=d.sender
            join accounts.member p on p.id=?
            order by d.id desc limit 50
            """, viewer, viewer, peer, before, peer, viewer, before, peer);
    }
}
