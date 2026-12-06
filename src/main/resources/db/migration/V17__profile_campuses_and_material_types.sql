alter table institutions.catalog_college add column campus_id uuid not null default gen_random_uuid();

-- Retain the publishing campus for legacy directory entries with an unambiguous catalog match.
update institutions.catalog_college c set campus_id = i.id
from institutions.institution i
where c.name = i.name and c.name in (
    select name from institutions.catalog_college group by name having count(*) = 1
);
alter table institutions.catalog_college add unique (campus_id);

alter table listings.listing add column material_type varchar(24),
    add check (material_type is null or (scope <> 'CAMPUS_MARKETPLACE' and material_type in
        ('NOTES','PYQ','LAB_MANUAL','CHEATSHEET','HANDWRITTEN','MID_SEM','END_SEM')));
create index listing_campus_material_type on listings.listing(institution_id, material_type, published_at desc, id)
    where status = 'APPROVED' and scope = 'CAMPUS_MATERIALS';
