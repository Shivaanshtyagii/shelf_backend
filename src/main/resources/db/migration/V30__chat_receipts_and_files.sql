-- A null delivery flag distinguishes legacy messages with unknown receipts.
alter table listings.direct_message
    add column delivered boolean,
    add column attachment uuid unique references assets.file(id),
    add column filename varchar(180);
alter table listings.direct_message alter column delivered set default false;

-- Assign once, so changing a display name preserves existing handle searches.
create sequence accounts.handle_number;
create function accounts.chat_handle(display_name text) returns text language sql volatile as $$
    select coalesce(nullif(left(regexp_replace(lower(display_name), '[^a-z0-9]', '', 'g'), 32), ''), 'member')
           || '_' || nextval('accounts.handle_number')
$$;
alter table accounts.member add column username text;
update accounts.member set username = accounts.chat_handle(display_name);
alter table accounts.member alter column username set not null;
create unique index member_username on accounts.member(username text_pattern_ops);
create index member_display_prefix on accounts.member(lower(display_name) text_pattern_ops);
create function accounts.set_username() returns trigger language plpgsql as $$
begin
    new.username := accounts.chat_handle(new.display_name);
    return new;
end $$;
create trigger assign_username before insert on accounts.member
    for each row execute function accounts.set_username();
