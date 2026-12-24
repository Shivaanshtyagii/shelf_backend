package com.shelf.api.listings.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Repository
public class ContentModerationRepository {
    private final JdbcTemplate db;
    ContentModerationRepository(JdbcTemplate db) { this.db = db; }

    public void enqueue(UUID id, int revision, boolean verified, String signals) {
        db.update("""
            insert into listings.content_moderation(listing_id, revision, moderation_status, moderation_provider, scanner_version, client_signals, trusted)
            values (?, ?, 'PENDING_REVIEW', 'NSFWJS_CLIENT', 'omni-moderation-latest', cast(? as jsonb),
                ? and exists(select 1 from listings.listing l join listings.listing prior on prior.owner_id=l.owner_id
                    where l.id=? and prior.id<>l.id and prior.status='APPROVED'))
            on conflict(listing_id) do update set revision=excluded.revision, moderation_status='PENDING_REVIEW',
                moderation_provider='NSFWJS_CLIENT', scanner_version=excluded.scanner_version, client_signals=case when excluded.client_signals='[]'::jsonb then listings.content_moderation.client_signals else excluded.client_signals end,
                trusted=excluded.trusted, moderated_at=null, sampled_pages='[]', flagged_page_numbers='[]', flag_reasons='[]', text_snippet=null
            """, id, revision, signals, verified, id);
    }

    public void clearClientSignals(UUID id) {
        db.update("update listings.content_moderation set client_signals='[]' where listing_id=?", id);
    }

    public void unavailable(UUID id) {
        db.update("update listings.content_moderation set flag_reasons='[\"Server moderation is not configured\"]'::jsonb where listing_id=? and moderated_at is null", id);
    }

    // Older scans treated a rate limit as a completed review. Requeue only that exact failure once.
    public void reopenRateLimitedScans() {
        db.update("""
            update listings.content_moderation m set moderated_at=null, flag_reasons='[]'
            from listings.listing l where l.id=m.listing_id and l.revision=m.revision and l.status='PENDING'
              and m.moderation_provider='OPENAI_OMNI' and m.moderation_status='PENDING_REVIEW'
              and m.moderated_at is not null and m.flagged_page_numbers='[]'::jsonb
              and jsonb_array_length(m.flag_reasons)=1
              and m.flag_reasons->>0 like 'Scan incomplete during % (moderation service HTTP 429)'
            """);
    }

    public List<UUID> pending() {
        return db.queryForList("""
            select m.listing_id from listings.content_moderation m join listings.listing l on l.id=m.listing_id
            where l.status='PENDING' and m.moderated_at is null order by m.trusted, m.listing_id limit 10
            """, UUID.class);
    }

    public Optional<Map<String,Object>> work(UUID id) {
        return db.queryForList("""
            select m.revision, m.trusted,
                (m.client_signals || coalesce((
                    select jsonb_agg(f.client_moderation_signals) from assets.file f
                    where (f.id=l.asset_id or f.id in (select asset_id from listings.listing_photo where listing_id=l.id))
                      and f.client_moderation_signals->>'clientFlagHint'='true'
                ), '[]'::jsonb))::text as signals
            from listings.content_moderation m
            join listings.listing l on l.id=m.listing_id where l.id=? and l.status='PENDING' and m.moderated_at is null
            """, id).stream().findFirst();
    }

    @Transactional
    public void finish(UUID id, int revision, String status, String pages, String flagged, String reasons, String snippet) {
        var locked = db.queryForList("select id from listings.listing where id=? and revision=? and status='PENDING' for update", id, revision);
        if (locked.isEmpty()) return;
        int changed = db.update("""
            update listings.content_moderation set moderation_status=?, moderation_provider='OPENAI_OMNI',
            sampled_pages=cast(? as jsonb), flagged_page_numbers=cast(? as jsonb), flag_reasons=cast(? as jsonb),
            text_snippet=?, moderated_at=now() where listing_id=? and revision=? and moderated_at is null
            """, status, pages, flagged, reasons, snippet, id, revision);
        if (changed == 1 && status.equals("APPROVED"))
            db.update("update listings.listing set status='APPROVED', published_at=now() where id=?", id);
    }

    public void manual(UUID id, String status) {
        db.update("update listings.content_moderation set moderation_status=?, moderation_provider='MANUAL', moderated_at=now() where listing_id=?", status, id);
    }
}
