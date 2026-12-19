-- Retain the listing foreign key and legacy upsert key while addressing other resource types.
alter table listings.review drop constraint review_pkey;
alter table listings.review alter column listing drop not null;
alter table listings.review add column subject_type varchar(48) not null default 'listing',
    add column external_subject uuid,
    add column subject_id uuid generated always as (coalesce(listing, external_subject)) stored,
    add constraint review_subject_shape check (
        (subject_type='listing' and listing is not null and external_subject is null) or
        (subject_type<>'listing' and listing is null and external_subject is not null)
    ),
    add unique(listing,reviewer),
    add primary key(subject_type,subject_id,reviewer);
create index ratings_recent_by_subject on listings.review(subject_type,subject_id,updated_at desc);
