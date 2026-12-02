create table institutions.catalog_college (
    code text primary key, name text not null, district text not null, state text not null,
    alias text, unique(code, name)
);
create table institutions.catalog_offering (
    code text not null references institutions.catalog_college, degree text not null,
    branch text not null, alias text, source_url text not null,
    primary key(code, degree, branch)
);
alter table accounts.member add column college_code text,
    add check (college_code is null or college_name is not null),
    add foreign key (college_code, college_name) references institutions.catalog_college(code, name);
