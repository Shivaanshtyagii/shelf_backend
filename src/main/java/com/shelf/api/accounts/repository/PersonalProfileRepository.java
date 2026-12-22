package com.shelf.api.accounts.repository;

import com.shelf.api.accounts.domain.PersonalProfile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class PersonalProfileRepository {
    private final JdbcClient db;

    PersonalProfileRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<UUID> campusOf(UUID memberId) {
        return db.sql("""
                select c.campus_id from accounts.member m
                join institutions.catalog_college c on c.code = m.college_code
                where m.id = :id
                """).param("id", memberId).query(UUID.class).optional();
    }

    public Optional<UUID> verifiedCampus(UUID memberId) {
        return db.sql("""
                select c.campus_id from accounts.member m join accounts.college_verification v
                  on v.member_id=m.id and v.code=m.college_code and v.status='VERIFIED'
                join institutions.catalog_college c on c.code=v.code where m.id=:id for share of m,v
                """).param("id", memberId).query(UUID.class).optional();
    }

    public PersonalProfile find(UUID memberId) {
        return db.sql("""
                select full_name, contact_email, mobile_number, college_name, college_code, course, specialisation,
                       semester, study_year, graduation_year, about, share_bio, share_academics, share_contact_email, profile_version
                from accounts.member where id = :memberId
                """).param("memberId", memberId).query(PersonalProfile.class).single();
    }

    public boolean replace(UUID memberId, PersonalProfile profile) {
        return db.sql("""
                update accounts.member set full_name = :fullName, contact_email = :contactEmail,
                    mobile_number = :mobileNumber, college_name = :collegeName, college_code = :collegeCode, course = :course,
                    specialisation = :specialisation, semester = :semester, study_year = :studyYear,
                    graduation_year = :graduationYear, about = :about, share_bio = coalesce(:shareBio, share_bio),
                    share_academics = coalesce(:shareAcademics, share_academics),
                    share_contact_email = coalesce(:shareContactEmail, share_contact_email), profile_version = profile_version + 1
                where id = :memberId and profile_version = :profileVersion
                """).param("memberId", memberId).param("profileVersion", profile.profileVersion())
                .param("fullName", profile.fullName()).param("contactEmail", profile.contactEmail())
                .param("mobileNumber", profile.mobileNumber()).param("collegeName", profile.collegeName())
                .param("collegeCode", profile.collegeCode()).param("course", profile.course()).param("specialisation", profile.specialisation())
                .param("semester", profile.semester()).param("studyYear", profile.studyYear())
                .param("shareContactEmail", profile.shareContactEmail()).param("shareBio", profile.shareBio()).param("shareAcademics", profile.shareAcademics())
                .param("graduationYear", profile.graduationYear()).param("about", profile.about()).update() == 1;
    }
}
