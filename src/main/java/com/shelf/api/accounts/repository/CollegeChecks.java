package com.shelf.api.accounts.repository;

import com.shelf.api.accounts.domain.CollegeCheck.*;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CollegeChecks {
    private final JdbcClient db;
    public CollegeChecks(JdbcClient db) { this.db = db; }
    public State state(UUID id, boolean lock) {
        if (lock) db.sql("select id from accounts.member where id=:id for update")
                .param("id", id).query(UUID.class).single();
        return db.sql("""
            select m.college_code code,m.college_name college,m.full_name,coalesce(v.status,'UNVERIFIED') status,
            v.method,v.reason,case when institutions.email_domain_eligible(lower(split_part(m.email,'@',2)), m.college_code)
                 then lower(m.email) end suggested_email
            from accounts.member m left join accounts.college_verification v on m.id=v.member_id and v.code=m.college_code
            where m.id=:id
            """).param("id",id).query(State.class).single();
    }
    public boolean matches(String domain,String code) {
        return db.sql("select institutions.email_domain_eligible(:domain, :code)")
            .param("domain",domain).param("code",code).query(Boolean.class).single();
    }
    public boolean issue(UUID id,String code,String email,String hash) {
        return db.sql("""
            insert into accounts.college_verification(member_id,code,status,method,college_email,otp_hash)
            values(:id,:code,'OTP_SENT','DOMAIN_OTP',:email,:hash)
            on conflict(member_id) do update set code=excluded.code,status='OTP_SENT',method='DOMAIN_OTP',college_email=:email,
            otp_hash=:hash,issued_at=now(),attempts=0,reason=null
            where accounts.college_verification.issued_at < now()-interval '1 minute'
            """).param("id",id).param("code",code).param("email",email).param("hash",hash).update()==1;
    }
    public String attempt(UUID id) {
        return db.sql("""
            update accounts.college_verification set attempts=attempts+1 where member_id=:id and status='OTP_SENT'
            and attempts<5 and issued_at>now()-interval '10 minutes' returning otp_hash
            """).param("id",id).query(String.class).optional().orElse("");
    }
    public boolean approveOtp(UUID id, String code) {
        String domain = db.sql("""
                select split_part(college_email, '@', 2) from accounts.college_verification
                where member_id=:id and code=:code and status='OTP_SENT'
                """).param("id", id).param("code", code).query(String.class).single();
        if (!matches(domain, code)) return false;
        if (!hasDomain(domain)) {
            // A first claim and a simultaneous parent-domain claim must see each other.
            db.sql("lock table institutions.college_domain in share row exclusive mode").update();
            if (!matches(domain, code)) return false;
            if (!hasDomain(domain)) {
                db.sql("""
                        insert into institutions.college_domain(domain, code, source)
                        values (:domain, :code, 'MAILBOX_OTP')
                        """).param("domain", domain).param("code", code).update();
            }
        }
        db.sql("""
                update accounts.college_verification set status='VERIFIED', verified_at=now(), otp_hash=null,
                verified_college_name=(select name from institutions.catalog_college where code=:code)
                where member_id=:id
                """).param("id", id).param("code", code).update();
        return true;
    }
    private boolean hasDomain(String domain) {
        return db.sql("select institutions.college_code_for_email_domain(:domain) is not null")
                .param("domain", domain).query(Boolean.class).single();
    }
    public void reset(UUID id) { db.sql("delete from accounts.college_verification where member_id=:id").param("id",id).update(); }
    public void decision(UUID id,String code,String status,String method,String reason,String hash) {
        reset(id);
        db.sql("""
            insert into accounts.college_verification(member_id,code,status,method,reason,enrollment_hash,verified_at)
            values(:id,:code,:status,:method,:reason,:hash,case when :status='VERIFIED' then now() end)
            """).param("id",id).param("code",code).param("status",status).param("method",method).param("reason",reason)
            .param("hash",hash).update();
    }
}
