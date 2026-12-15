alter table listings.listing
    add column branch varchar(160),
    add constraint listing_branch_for_campus_materials
        check (branch is null or (scope = 'CAMPUS_MATERIALS' and length(trim(branch)) > 0));
