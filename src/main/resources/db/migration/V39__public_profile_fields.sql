update accounts.member set share_bio=true, share_academics=true, share_contact_email=true;
alter table accounts.member
    alter column share_bio set default true,
    alter column share_academics set default true,
    alter column share_contact_email set default true;
