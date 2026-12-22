create table assets.photo_moderation (
 asset_id uuid primary key references assets.file(id) on delete cascade,
 owner_id uuid not null references accounts.member(id) on delete cascade,
 moderation_status text not null check (moderation_status in ('APPROVED','PENDING_REVIEW','QUARANTINED','REJECTED')),
 client_hint boolean not null default false,
 flag_reason text,
 moderated_at timestamptz,
 moderated_by uuid references accounts.member(id) on delete set null,
 moderation_provider text not null default 'NSFWJS_CLIENT',
 created_at timestamptz not null default now()
);
create unique index photo_moderation_one_pending on assets.photo_moderation(owner_id)
 where moderation_status in ('PENDING_REVIEW','QUARANTINED');
