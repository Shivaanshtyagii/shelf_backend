create table listings.follow (
 follower uuid references accounts.member on delete cascade,
 author uuid references accounts.member on delete cascade,
 primary key(follower,author), check(follower <> author)
);
create index follows_by_author on listings.follow(author);
create table listings.review (
 listing uuid references listings.listing on delete cascade,
 reviewer uuid references accounts.member on delete cascade,
 stars smallint not null check(stars between 1 and 5),
 body varchar(1200) not null,
 updated_at timestamptz not null default now(),
 primary key(listing,reviewer)
);
create table listings.bookmark (
 member uuid references accounts.member on delete cascade,
 listing uuid references listings.listing on delete cascade,
 created_at timestamptz not null default now(),
 primary key(member,listing)
);
create table listings.direct_message (
 id bigint generated always as identity primary key,
 sender uuid not null references accounts.member on delete cascade,
 recipient uuid not null references accounts.member on delete cascade,
 body varchar(2000) not null, sent_at timestamptz not null default now(),
 check(sender <> recipient)
);
create index message_in on listings.direct_message(recipient,id desc);
create index message_out on listings.direct_message(sender,id desc);
create table listings.note_activity (
 listing uuid primary key references listings.listing on delete cascade,
 views bigint not null default 0, downloads bigint not null default 0
);
create index review_by_updated on listings.review(listing, updated_at desc);
create index bookmarks_by_member on listings.bookmark(member, created_at desc);
