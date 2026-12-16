create index listing_campus_branch_semester
    on listings.listing (institution_id, lower(branch), semester)
    where scope = 'CAMPUS_MATERIALS' and status = 'APPROVED';
