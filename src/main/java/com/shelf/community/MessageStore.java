package com.shelf.community;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

public class MessageStore implements Messaging {
    private final JdbcTemplate db;
    public MessageStore(JdbcTemplate db) { this.db = db; }
    public void send(UUID sender, UUID recipient, String text) {
        if(text == null || text.isBlank() || text.length()>2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid message.");
        if(sender.equals(recipient)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose another recipient.");
        if(db.update("insert into listings.direct_message(sender,recipient,body) select ?,id,? from accounts.member where id=?",
            sender,text.strip(),recipient)==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Recipient unavailable.");
    }

    public long unread(UUID viewer) {
        return db.queryForObject("select count(*) from listings.direct_message where recipient=? and unread", Long.class, viewer);
    }

    public void read(UUID viewer, UUID peer, long through) {
        db.update("update listings.direct_message set unread=false where recipient=? and sender=? and unread and id<=?",
                viewer, peer, through);
    }

    public List<Map<String,Object>> inbox(UUID viewer, int offset) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid inbox offset.");
        return db.queryForList("""
            with latest as (
                select peer, max(id) id from (
                    select id, recipient peer from listings.direct_message where sender=?
                    union all
                    select id, sender peer from listings.direct_message where recipient=?
                ) messages
                group by peer
                order by max(id) desc limit 50 offset ?
            )
            select d.id, latest.peer, d.body, d.sent_at, m.display_name,
                   (select count(*) from listings.direct_message
                    where recipient=? and sender=latest.peer and unread) unread_count
            from latest join listings.direct_message d on d.id=latest.id
            join accounts.member m on m.id=latest.peer
            order by d.id desc
            """, viewer, viewer, offset, viewer);
    }

    public List<Map<String,Object>> conversation(UUID viewer, UUID peer, long before) {
        return db.queryForList("""
            select d.id, d.body, d.sent_at, d.sender=? outgoing, m.display_name, p.display_name peer_name
            from (
                (select id, body, sent_at, sender from listings.direct_message
                 where sender=? and recipient=? and id < ? order by id desc limit 50)
                union all
                (select id, body, sent_at, sender from listings.direct_message
                 where sender=? and recipient=? and id < ? order by id desc limit 50)
            ) d
            join accounts.member m on m.id=d.sender
            join accounts.member p on p.id=?
            order by d.id desc limit 50
            """, viewer, viewer, peer, before, peer, viewer, before, peer);
    }
}
