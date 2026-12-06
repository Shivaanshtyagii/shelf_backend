create index catalog_college_normalized_name on institutions.catalog_college(lower(btrim(name)));

create function accounts.resolve_profile_college() returns trigger language plpgsql as $$
declare
    resolved_code text;
    resolved_name text;
begin
    if new.college_code is null and new.college_name is not null then
        select min(c.code), min(c.name) into resolved_code, resolved_name
        from institutions.catalog_college c
        where lower(btrim(c.name)) = lower(btrim(new.college_name))
           or c.code in (select a.code from institutions.catalog_alias a where lower(a.alias) = lower(btrim(new.college_name)))
        having count(*) = 1;
        if resolved_code is not null then
            new.college_code := resolved_code;
            new.college_name := resolved_name;
        end if;
    end if;
    return new;
end $$;

create trigger canonicalize_profile_college before insert or update of college_code,college_name on accounts.member
for each row execute function accounts.resolve_profile_college();
update accounts.member set college_name=college_name where college_name is not null and college_code is null;

update accounts.college_verification set status='REJECTED', reason='Upload your college ID again for automated verification.'
where status='PENDING_REVIEW';
drop index accounts.college_review_queue;
alter table accounts.college_verification drop column proof, drop column mime, drop column request_id,
    add check(status in ('OTP_SENT','VERIFIED','REJECTED'));
