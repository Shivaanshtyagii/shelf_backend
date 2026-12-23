alter table accounts.member add column disabled_at timestamptz;

create table accounts.owner_audit (
    id bigint generated always as identity primary key,
    actor_id uuid not null,
    action varchar(32) not null check (action in ('EDIT_MEMBER','REMOVE_MEMBER','EDIT_LISTING','REMOVE_LISTING')),
    target_id uuid not null,
    affected_listings integer not null default 0,
    created_at timestamptz not null default now()
);

-- Serialize publication with account removal, including requests already in flight.
create function listings.require_active_listing_owner() returns trigger language plpgsql as $$
declare
    disabled timestamptz;
begin
    if new.status <> 'ARCHIVED' then
        select disabled_at into disabled from accounts.member where id = new.owner_id for share;
        if disabled is not null then
            raise exception 'Listing owner is inactive' using errcode = '23514';
        end if;
    end if;
    return new;
end $$;
create trigger listing_owner_active before insert or update of status, owner_id on listings.listing
    for each row execute function listings.require_active_listing_owner();
