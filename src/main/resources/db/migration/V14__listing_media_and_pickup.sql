alter table listings.listing
    drop constraint listing_check1,
    add column pickup_location varchar(240),
    add column extra_photo_count integer not null default 0 check (extra_photo_count between 0 and 11);

create table listings.listing_photo (
    listing_id uuid not null references listings.listing(id) on delete cascade,
    position integer not null check (position between 1 and 11),
    asset_id uuid not null unique,
    primary key (listing_id, position)
);
