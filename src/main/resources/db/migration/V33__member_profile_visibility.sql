alter table accounts.member
    add column share_bio boolean not null default false,
    add column share_academics boolean not null default false;
