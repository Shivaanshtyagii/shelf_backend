create function institutions.college_code_for_email_domain(email_domain text)
returns text language sql stable as $$
    with recursive suffixes(domain, depth) as (
        select lower(email_domain), 0
        where length(email_domain) <= 253
          and lower(email_domain) ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$'
        union all
        select substring(domain from strpos(domain, '.') + 1), depth + 1
        from suffixes
        where strpos(substring(domain from strpos(domain, '.') + 1), '.') > 0
    )
    select mapped.code
    from suffixes s join institutions.college_domain mapped on mapped.domain = s.domain
    order by s.depth
    limit 1
$$;
