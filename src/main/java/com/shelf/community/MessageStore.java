package com.shelf.community;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RestController;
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

    public List<Map<String,Object>> inbox(UUID viewer, int offset) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid inbox offset.");
        return db.queryForList("""
            select latest.*, m.display_name from (
                select distinct on (peer) * from (
                    select id, recipient peer, body, sent_at from listings.direct_message where sender=?
                    union all
                    select id, sender peer, body, sent_at from listings.direct_message where recipient=?
                ) messages order by peer, id desc
            ) latest join accounts.member m on m.id=latest.peer
            order by latest.id desc limit 50 offset ?
            """,viewer,viewer,offset);
    }

    public List<Map<String,Object>> conversation(UUID viewer, UUID peer, long before) {
        return db.queryForList("""
            select d.id, d.body, d.sent_at, d.sender=? outgoing, m.display_name
            from listings.direct_message d join accounts.member m on m.id=d.sender
            where d.id < ? and ((sender=? and recipient=?) or (sender=? and recipient=?))
            order by d.id desc limit 50
            """,viewer,before,viewer,peer,peer,viewer);
    }
}
