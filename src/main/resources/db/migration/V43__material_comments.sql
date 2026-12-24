create table listings.material_comment (
    id uuid primary key,
    material_id uuid not null references listings.listing on delete cascade,
    parent_id uuid,
    author_id uuid not null references accounts.member on delete cascade,
    content varchar(2000) not null check (length(trim(content)) > 0),
    mentions text[] not null default '{}',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (material_id, id),
    foreign key (material_id, parent_id) references listings.material_comment(material_id, id) on delete cascade
);
create index comments_by_material on listings.material_comment(material_id, created_at, id);
create index comment_replies on listings.material_comment(parent_id);
create table listings.comment_like (
    comment_id uuid references listings.material_comment on delete cascade,
    member_id uuid references accounts.member on delete cascade,
    primary key (comment_id, member_id)
);
