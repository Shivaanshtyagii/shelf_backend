package com.shelf.community;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

public class RatingStore implements Ratings {
    private final JdbcTemplate db;
    public RatingStore(JdbcTemplate db) { this.db = db; }

    public void submit(String kind, UUID subject, UUID viewer, Review review) {
        if (!kind.matches("[a-z][a-z0-9_-]{0,47}") || review.stars() < 1 || review.stars() > 5 || review.body()==null || review.body().length()>1200)
            throw new ResponseStatusException(BAD_REQUEST,"Invalid rating.");
        db.update("""
            insert into listings.review(subject_type,listing,external_subject,reviewer,stars,body) values(?,?,?,?,?,?)
            on conflict(subject_type,subject_id,reviewer) do update set stars=excluded.stars,body=excluded.body,updated_at=now()
            """,kind,kind.equals("listing") ? subject : null,kind.equals("listing") ? null : subject,viewer,review.stars(),review.body().strip());
    }

    public Summary summary(String kind, UUID subject, UUID viewer) {
        return new Summary(
            db.queryForList("select stars,body from listings.review where subject_type=? and subject_id=? and reviewer=?",kind,subject,viewer),
            db.queryForList("select stars,count(*) votes from listings.review where subject_type=? and subject_id=? group by stars order by stars desc",kind,subject),
            db.queryForList("""
                select case when subject_type='member' and lower(display_name)=lower(email) then username else display_name end display_name,stars,body,
                    listings.review.updated_at as reviewed_at,
                    case when subject_type='member' and share_academics then course end as course,
                    case when subject_type='member' and share_academics then college_name end as college_name
                from listings.review join accounts.member on reviewer=id
                where subject_type=? and subject_id=? order by listings.review.updated_at desc, reviewer limit 30
                """,kind,subject));
    }
    public Map<String,Object> authorSummary(UUID author) {
        return db.queryForMap("""
            select round(avg(r.stars),1) rating,count(*) rating_count from listings.review r
            join listings.listing l on l.id=r.listing where l.owner_id=? and l.status='APPROVED'
            """,author);
    }
}
