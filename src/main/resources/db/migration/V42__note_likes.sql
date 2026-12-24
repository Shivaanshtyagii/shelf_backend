create table listings.note_like (
    listing uuid references listings.listing on delete cascade,
    member uuid references accounts.member on delete cascade,
    primary key (listing, member)
);
