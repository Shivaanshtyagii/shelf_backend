-- Replace the unnamed material type check added by V17.
do $$
declare
    constraint_name text;
begin
    select conname into strict constraint_name
    from pg_constraint
    where conrelid = 'listings.listing'::regclass
      and contype = 'c'
      and pg_get_constraintdef(oid) like '%material_type%';
    execute format('alter table listings.listing drop constraint %I', constraint_name);
end $$;

alter table listings.listing
    add column custom_material_type varchar(80),
    add constraint listing_material_type_check check (
        material_type is null or (scope <> 'CAMPUS_MARKETPLACE' and material_type in
            ('NOTES','PYQ','LAB_MANUAL','CHEATSHEET','HANDWRITTEN','MID_SEM','END_SEM','OTHER'))
    ),
    add constraint listing_custom_material_type_check check (
        case when material_type = 'OTHER'
            then custom_material_type is not null and trim(custom_material_type) <> ''
            else custom_material_type is null
        end
    );
