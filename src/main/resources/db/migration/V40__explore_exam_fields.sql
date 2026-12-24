alter table listings.listing
    add column exam_name varchar(100),
    add column topics text[],
    add constraint explore_exam_details check (
        (exam_name is null and topics is null) or
        (scope = 'EXPLORE' and exam_name is not null and topics is not null and cardinality(topics) between 1 and 10)
    );
