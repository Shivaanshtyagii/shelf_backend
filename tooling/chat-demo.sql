-- Run with psql against the migrated local chat_demo database only.
\set ON_ERROR_STOP on
begin;
do $$
begin
    if current_database() <> 'chat_demo' or inet_server_addr() is distinct from '127.0.0.1'::inet then
        raise exception 'Requires chat_demo on local IPv4 loopback';
    end if;
end $$;
create extension if not exists pgcrypto;
insert into accounts.member(id, email, display_name, password_hash, verified)
select gen_random_uuid(), login || '@example.test', display_name, crypt('ShelfDemo42!', gen_salt('bf')), true
from (values ('maya','Maya Shah'), ('arjun','Arjun Rao'), ('riya','Riya Kapoor')) demo(login,display_name)
on conflict(email) do nothing;

insert into listings.direct_message(sender, recipient, body, sent_at, delivered, unread)
select a.id, b.id, demo.body, now() - age_minutes * interval '1 minute', demo.delivered, demo.unread
from (values
    ('arjun','maya','Do you have the circuits notes?', 20,true,false),
    ('maya','arjun','Yes! I marked the examples on page 6 📚', 17,true,false),
    ('arjun','maya','Thanks! Meet at the library?', 14,true,false),
    ('maya','arjun','Sure, how about 4?', 10,true,true),
    ('maya','arjun','I’ll bring the lab sheets too 👍', 4,false,true),
    ('riya','maya','Are you joining the study group tomorrow? 😊', 8,false,true)
) demo(author,peer,body,age_minutes,delivered,unread)
join accounts.member a on a.email = author || '@example.test'
join accounts.member b on b.email = peer || '@example.test'
where not exists(select 1 from listings.direct_message d where d.sender=a.id and d.recipient=b.id and d.body=demo.body)
order by age_minutes desc;
commit;
