alter table listings.listing add column pickup_place_id text;
alter table pickup.request add constraint pickup_listing_fk
    foreign key (listing_id) references listings.listing(id) on delete cascade not valid;
