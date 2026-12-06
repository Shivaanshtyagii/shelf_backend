create table institutions.college_domain (
    domain text primary key, code text not null references institutions.catalog_college(code)
);
insert into institutions.college_domain values
 ('svnit.ac.in','U-0149'),('iitd.ac.in','U-0100'),('iith.ac.in','U-0013'),
 ('iitg.ac.in','U-0053'),('iitgn.ac.in','U-0139'),('nitw.ac.in','U-0025');

create table accounts.college_verification (
 request_id uuid not null default gen_random_uuid(),
 member_id uuid primary key references accounts.member(id) on delete cascade,
 code text not null references institutions.catalog_college(code),
 status text not null check(status in ('OTP_SENT','PENDING_REVIEW','VERIFIED','REJECTED')),
 method text not null, college_email text, otp_hash text, issued_at timestamptz not null default now(),
 attempts integer not null default 0, verified_at timestamptz, enrollment_hash text unique,
 reason text, proof bytea, mime text
);
create index college_review_queue on accounts.college_verification(issued_at) where status='PENDING_REVIEW';

create function accounts.guard_college_change() returns trigger language plpgsql as $$
begin
 if new.college_code is distinct from old.college_code or new.full_name is distinct from old.full_name then
   if exists(select 1 from accounts.college_verification where member_id=new.id and status='VERIFIED'
      and (new.college_code is distinct from old.college_code or method <> 'DOMAIN_OTP')) then
      raise exception 'Reset college verification before changing verified details' using errcode='23514';
   end if;
   delete from accounts.college_verification where member_id=new.id and status <> 'VERIFIED';
 end if;
 return new;
end $$;
create trigger guard_college before update of college_code,full_name on accounts.member
for each row execute function accounts.guard_college_change();

alter table listings.listing
    add column semester smallint check (semester is null or (scope='CAMPUS_MATERIALS' and semester between 1 and 99)),
    add column item_condition text check (item_condition is null or (scope='CAMPUS_MARKETPLACE' and item_condition in ('NEW','LIKE_NEW','GOOD','FAIR')));
