alter table accounts.member add column graduation_year integer check (graduation_year between 1900 and 2200);
