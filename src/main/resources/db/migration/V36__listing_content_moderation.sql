create table listings.content_moderation (
 listing_id uuid primary key references listings.listing(id) on delete cascade,
 revision integer not null,
 moderation_status text not null check (moderation_status in ('APPROVED','PENDING_REVIEW','QUARANTINED','REJECTED')),
 moderation_provider text not null,
 sampled_pages jsonb not null default '[]',
 flagged_page_numbers jsonb not null default '[]',
 flag_reasons jsonb not null default '[]',
 client_signals jsonb not null default '[]',
 scanner_version text not null,
 moderated_at timestamptz,
 text_snippet text,
 trusted boolean not null default false
);
