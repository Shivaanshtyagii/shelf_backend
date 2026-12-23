package com.shelf.api.assets.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Repository
public class PhotoModerationRepository {
    private final JdbcTemplate db;
    PhotoModerationRepository(JdbcTemplate db) { this.db=db; }

    public boolean enqueue(UUID asset, UUID owner, boolean hint) {
        return db.update("""
            insert into assets.photo_moderation(asset_id,owner_id,moderation_status,client_hint)
            values (?,?,'PENDING_REVIEW',? or exists(select 1 from assets.file where id=? and client_moderation_signals->>'clientFlagHint'='true')) on conflict do nothing
            """,asset,owner,hint,asset)==1;
    }

    public void unavailable(UUID id) {
        db.update("update assets.photo_moderation set flag_reason='Server moderation is not configured' where asset_id=? and moderated_at is null",id);
    }

    public List<UUID> pending() {
        return db.queryForList("select asset_id from assets.photo_moderation where moderated_at is null order by created_at limit 10",UUID.class);
    }

    public Optional<Map<String,Object>> work(UUID asset) {
        return db.queryForList("select * from assets.photo_moderation where asset_id=? and moderated_at is null and moderation_status='PENDING_REVIEW'",asset).stream().findFirst();
    }

    public List<Map<String,Object>> queue() {
        return db.queryForList("""
            select asset_id,owner_id,moderation_status,flag_reason from assets.photo_moderation
            where moderation_status in ('PENDING_REVIEW','QUARANTINED') order by created_at limit 100
            """);
    }

    @Transactional
    public boolean decide(UUID id, String status, String reason, UUID moderator) {
        boolean manual=moderator!=null;
        var rows=db.queryForList("""
            select owner_id from assets.photo_moderation where asset_id=? and moderation_status in ('PENDING_REVIEW','QUARANTINED')
            and (? or moderated_at is null) for update
            """,id,manual);
        if(rows.isEmpty()) return false;
        UUID owner=(UUID)rows.getFirst().get("owner_id");
        if(status.equals("APPROVED")) {
            var previous=db.queryForList("select photo_asset_id from accounts.member where id=? and disabled_at is null for update",owner);
            if(previous.isEmpty()) {
                status="REJECTED";
                reason="Member account unavailable";
                db.update("update assets.file set claimed=false,created_at=now() where id=?",id);
            } else {
                db.update("update accounts.member set photo_asset_id=? where id=?",id,owner);
                var old=previous.getFirst().get("photo_asset_id");
                if(old!=null && !old.equals(id)) db.update("update assets.file set claimed=false,created_at=now() where id=?",old);
            }
        } else if(status.equals("REJECTED")) {
            db.update("update assets.file set claimed=false,created_at=now() where id=?",id);
        }
        db.update("update assets.photo_moderation set moderation_status=?,flag_reason=?,moderated_at=now(),moderated_by=?,moderation_provider=? where asset_id=?",status,reason,moderator,manual?"MANUAL":"OPENAI_OMNI",id);
        return true;
    }
}
