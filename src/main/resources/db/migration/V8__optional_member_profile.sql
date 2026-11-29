alter table accounts.member
    add column full_name varchar(160),
    add column contact_email varchar(254),
    add column mobile_number varchar(16),
    add column college_name varchar(200),
    add column course varchar(120),
    add column specialisation varchar(160),
    add column semester smallint check (semester between 1 and 99),
    add column study_year smallint check (study_year between 1 and 99),
    add column about varchar(2000),
    add column profile_version bigint not null default 0;
