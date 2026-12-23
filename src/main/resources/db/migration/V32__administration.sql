alter table accounts.member add column suspended_until timestamptz;
create table moderation.admin_event (
 id bigint generated always as identity primary key,
 actor text not null, action text not null, target uuid not null,
 reason text not null, created_at timestamptz not null default now()
);
-- Prevent a still-valid external identity from reprovisioning a deleted member.
create table accounts.removed_identity (neon_subject text primary key);
