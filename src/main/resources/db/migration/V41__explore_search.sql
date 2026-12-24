-- Keep the existing campus search vector and index intact. Only Explore uses this expression.
create function listings.explore_search(base tsvector, exam text, topics text[], kind text, custom_type text)
returns tsvector language sql immutable parallel safe as $$
    select base ||
        setweight(to_tsvector('simple', coalesce(exam, '')), 'A') ||
        setweight(to_tsvector('simple', coalesce(array_to_string(topics, ' '), '')), 'B') ||
        to_tsvector('simple', case kind
            when 'PYQ' then 'PYQ PYQs previous year questions past papers'
            when 'LAB_MANUAL' then 'lab manual manuals'
            when 'CHEATSHEET' then 'cheatsheet cheatsheets cheat sheet'
            when 'HANDWRITTEN' then 'handwritten notes'
            when 'NOTES' then 'study notes'
            when 'MID_SEM' then 'mid sem semester'
            when 'END_SEM' then 'end sem semester'
            else coalesce(custom_type, '') end)
$$;

create index listing_explore_search on listings.listing using gin
    (listings.explore_search(search_document, exam_name, topics, material_type, custom_material_type))
    where status = 'APPROVED' and scope = 'EXPLORE';
