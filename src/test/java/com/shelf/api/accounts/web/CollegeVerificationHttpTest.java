package com.shelf.api.accounts.web;

import com.shelf.api.HttpTestSupport;
import com.shelf.api.accounts.integration.CollegeProofReader;
import com.shelf.api.accounts.service.CollegeVerification;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CollegeVerificationHttpTest extends HttpTestSupport {
    private static final String BASE="/account/college-verification";
    @Autowired CollegeVerification verification;
    @MockitoBean CollegeProofReader reader;

    @Test void personalMailboxCanUseStudentIdWhenProofReaderIsAvailable() throws Exception {
        var student = member("card-student", collegeA);
        String email = student.id() + "@gmail.com";
        db.sql("update accounts.member set email=:email, full_name='Test Student' where id=:id")
                .param("email", email).param("id", student.id()).update();
        var browser = student.browser();
        var status = JSON.readTree(browser.get(BASE).body());
        assertThat(status.get("suggestedEmail").isNull()).isTrue();
        assertThat(status.get("studentIdAvailable").asBoolean()).isFalse();
        assertThat(browser.post(BASE + "/email", Map.of("email", email)).statusCode()).isEqualTo(400);

        String proof = "%PDF-1.7\nSynthetic proof";
        assertThat(browser.postPdf(BASE + "/proof", proof).statusCode()).isEqualTo(503);
        verify(reader, never()).inspect(anyString(), anyString(), any(byte[].class), anyString());

        when(reader.isAvailable()).thenReturn(true);
        when(reader.inspect("Test Student", "Pilot College " + collegeA,
                proof.getBytes(StandardCharsets.UTF_8), "application/pdf"))
                .thenReturn(new CollegeProofReader.Result("MATCH", 0.98, "EC-102", null));
        assertThat(JSON.readTree(browser.get(BASE).body()).get("studentIdAvailable").asBoolean()).isTrue();
        assertThat(browser.postPdf(BASE + "/proof", proof).statusCode()).isEqualTo(200);
        assertThat(browser.get(BASE).body()).contains("VERIFIED", "DOCUMENT_AI");
    }

    @Test void secondaryAddressMustMatchSelectedCollegeAndOtpCanBeUsedOnce() throws Exception {
        var member=member("student",collegeA);
        db.sql("insert into institutions.college_domain values(:domain,:code)").param("domain",domainA)
                .param("code",collegeA.toString()).update();
        var browser=member.browser();
        assertThat(browser.post(BASE+"/email",Map.of("email","student@example.org")).statusCode()).isEqualTo(400);
        assertThat(browser.post(BASE+"/email",Map.of("email","student@"+domainA)).statusCode()).isEqualTo(200);
        var sent=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        var code=Pattern.compile("[0-9]{6}").matcher(sent.getValue().getText());
        assertThat(code.find()).isTrue();
        assertThat(browser.post(BASE+"/confirm",Map.of("otp",code.group())).statusCode()).isEqualTo(200);
        assertThat(browser.get(BASE).body()).contains("VERIFIED","DOMAIN_OTP");
        assertThat(browser.post(BASE+"/confirm",Map.of("otp",code.group())).statusCode()).isEqualTo(409);
        assertThat(browser.delete(BASE).statusCode()).isEqualTo(200);
        assertThat(browser.get(BASE).body()).contains("UNVERIFIED");
    }

    @Test void verifiedRootCoversDepartmentAddressesWithMoreSpecificMappingsTakingPriority() throws Exception {
        var member = member("electronics-student", collegeA);
        db.sql("""
                update accounts.member m set college_code = c.code, college_name = c.name
                from institutions.catalog_college c where m.id = :id and c.code = 'U-0149'
                """).param("id", member.id()).update();
        db.sql("insert into institutions.college_domain values ('partner.svnit.ac.in', :otherCollege)")
                .param("otherCollege", collegeB.toString()).update();
        db.sql("update accounts.member set email = 'student@students.eced.svnit.ac.in' where id = :id")
                .param("id", member.id()).update();
        var browser = member.browser();
        assertThat(browser.get(BASE).body()).contains("student@students.eced.svnit.ac.in");
        for (var address : new String[]{"student@eced.svnit.ac.in.example.org", "student@gmail.com",
                                       "student@dept.partner.svnit.ac.in", "student@.svnit.ac.in"}) {
            assertThat(browser.post(BASE + "/email", Map.of("email", address)).statusCode()).isEqualTo(400);
        }
        assertThat(browser.post(BASE + "/email", Map.of("email", "student@dept.svnit.ac.in")).statusCode()).isEqualTo(200);
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly("student@dept.svnit.ac.in");
    }

    @Test void unknownAcademicDomainIsClaimedOnlyAfterConfirmation() throws Exception {
        var first = member("first-claim", collegeA);
        var second = member("competing-claim", collegeB);
        String domain = collegeA + ".edu.in";
        String email = "student@" + domain;
        db.sql("update accounts.member set email=:email where id=:id")
                .param("email", email).param("id", first.id()).update();
        assertThat(first.browser().get(BASE).body()).contains(email);
        assertThat(first.browser().post(BASE + "/email", Map.of()).statusCode()).isEqualTo(200);
        assertThat(second.browser().post(BASE + "/email", Map.of("email", "another@" + domain)).statusCode()).isEqualTo(200);
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, org.mockito.Mockito.times(2)).send(sent.capture());
        assertThat(db.sql("select count(*) from institutions.college_domain where domain=:domain")
                .param("domain", domain).query(Integer.class).single()).isZero();
        var messages = sent.getAllValues();
        assertThat(first.browser().post(BASE + "/confirm", Map.of("otp", otp(messages.get(0)))).statusCode()).isEqualTo(200);
        assertThat(second.browser().post(BASE + "/confirm", Map.of("otp", otp(messages.get(1)))).statusCode()).isEqualTo(400);
        assertThat(db.sql("select verified_college_name from accounts.college_verification where member_id=:id")
                .param("id", first.id()).query(String.class).single()).isEqualTo("Pilot College " + collegeA);
        assertThat(db.sql("select code from institutions.college_domain where domain=:domain")
                .param("domain", domain).query(String.class).single()).isEqualTo(collegeA.toString());
    }

    @Test void expiredAndExhaustedChallengesCannotClaimDomains() throws Exception {
        var student = member("expiry", collegeA);
        String domain = collegeA + ".res.in";
        var browser = student.browser();
        assertThat(browser.post(BASE + "/email", Map.of("email", "Student@" + domain.toUpperCase(java.util.Locale.ROOT))).statusCode()).isEqualTo(200);
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly("student@" + domain);
        String otp = otp(sent.getValue());
        String wrong = otp.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThat(browser.post(BASE + "/confirm", Map.of("otp", wrong)).statusCode()).isEqualTo(400);
        }
        assertThat(browser.post(BASE + "/confirm", Map.of("otp", otp)).statusCode()).isEqualTo(400);
        db.sql("update accounts.college_verification set attempts=0, issued_at=now()-interval '11 minutes' where member_id=:id")
                .param("id", student.id()).update();
        assertThat(browser.post(BASE + "/confirm", Map.of("otp", otp)).statusCode()).isEqualTo(400);
        assertThat(db.sql("select count(*) from institutions.college_domain where domain=:domain")
                .param("domain", domain).query(Integer.class).single()).isZero();
    }

    private static String otp(SimpleMailMessage message) {
        var match = Pattern.compile("[0-9]{6}").matcher(message.getText());
        assertThat(match.find()).isTrue();
        return match.group();
    }

    @Test void proofApprovalRejectsDuplicateEnrollmentAndClearMismatches() throws Exception {
        var first = member("first", collegeA);
        var second = member("second", collegeA);
        var match = new CollegeProofReader.Result("MATCH", 0.98, "EC-101", null);
        verification.record(first.id(), verification.state(first.id()), match);
        assertThat(first.browser().get(BASE).body()).contains("VERIFIED", "DOCUMENT_AI");
        assertThat(db.sql("select length(enrollment_hash)=64 from accounts.college_verification where member_id=:id")
                .param("id", first.id()).query(Boolean.class).single()).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                verification.record(second.id(), verification.state(second.id()), match))
                .hasMessageContaining("already linked");
        verification.record(second.id(), verification.state(second.id()),
                new CollegeProofReader.Result("INVALID", 0.98, null, "Expired ID"));
        assertThat(second.browser().get(BASE).body()).contains("REJECTED", "Expired ID");
    }

}
