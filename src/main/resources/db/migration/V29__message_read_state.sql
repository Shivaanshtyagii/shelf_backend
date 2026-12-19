-- Historical messages have no reliable read state.
alter table listings.direct_message add column unread boolean not null default false;
alter table listings.direct_message alter column unread set default true;
create index unread_by_recipient on listings.direct_message(recipient, sender, id) where unread;
create index message_by_participants on listings.direct_message(sender, recipient, id desc);
