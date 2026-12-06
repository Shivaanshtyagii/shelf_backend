package com.shelf.api.accounts.service;

import com.shelf.api.accounts.api.Member;
import com.shelf.api.accounts.domain.CollegeCheck;
import com.shelf.api.accounts.integration.CollegeProofReader;
import com.shelf.api.accounts.repository.CollegeChecks;
import com.shelf.api.common.error.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
public class CollegeVerification {
    private final CollegeChecks checks;
    private final PasswordEncoder encoder;
    private final JavaMailSender mail;
    private final String from;
    private final SecureRandom random=new SecureRandom();
    public CollegeVerification(CollegeChecks checks,PasswordEncoder encoder,JavaMailSender mail,
                               @Value("${shelf.mail-from}") String from) {
        this.checks=checks; this.encoder=encoder; this.mail=mail; this.from=from;
    }
    public CollegeCheck.State state(UUID id) { return checks.state(id,false); }
    private CollegeCheck.State editable(UUID id) {
        var state=checks.state(id,true);
        if(state.code()==null) throw DomainException.badRequest("Choose and save your college in Edit profile first.");
        if(state.status().equals("VERIFIED")) throw DomainException.conflict("Your college is already verified.");
        return state;
    }
    @Transactional
    public void issue(Member member,String address) {
        var state=editable(member.id());
        String email=(address==null || address.isBlank()?member.email():address).strip().toLowerCase(Locale.ROOT);
        if(email.length() > 254 || email.indexOf('@') > 64 || email.startsWith(".") || email.contains("..")
                || email.contains(".@") || !email.matches("[a-z0-9._%+\\-]+@[a-z0-9.\\-]+") || !checks.matches(email.substring(email.indexOf('@')+1),state.code()))
            throw DomainException.badRequest("Use an email issued by your selected college, or verify with student ID.");
        String otp=String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000));
        if(!checks.issue(member.id(),state.code(),email,encoder.encode(otp))) throw DomainException.conflict("Wait one minute before requesting another code.");
        var message=new SimpleMailMessage();
        message.setFrom(from); message.setTo(email); message.setSubject("Verify your college on Shelf");
        message.setText("Your college verification code is "+otp+". It expires in 10 minutes.");
        try {
            mail.send(message);
        } catch (MailException ex) {
            throw DomainException.unavailable("Shelf could not send the verification code. Try again later or use your college ID.");
        }
    }
    @Transactional
    public boolean confirm(UUID id,String otp) {
        var state = editable(id);
        String hash=checks.attempt(id);
        if(hash.isEmpty() || !encoder.matches(otp,hash)) return false;
        return checks.approveOtp(id, state.code());
    }
    @Transactional
    public void reset(UUID id) { if (!checks.state(id,true).status().equals("VERIFIED")) throw DomainException.conflict("Only a verified college can be reset.");
        checks.reset(id); }

    @Transactional
    public void record(UUID id,CollegeCheck.State initial,CollegeProofReader.Result result) {
        var state=editable(id);
        if(!state.equals(initial)) throw DomainException.conflict("Your profile or verification changed. Try again.");
        if("MATCH".equals(result.verdict()) && result.confidence()>=0.95 && result.confidence()<=1 && validRoll(result.enrollment()))
            approve(id,state.code(),"DOCUMENT_AI",result.enrollment());
        else if("INVALID".equals(result.verdict()) && result.confidence()>=0.95 && result.confidence()<=1)
            checks.decision(id,state.code(),"REJECTED","DOCUMENT_AI",result.reason(),null);
        else checks.decision(id,state.code(),"REJECTED","DOCUMENT_AI","The ID details could not be confirmed. Upload a clearer current ID matching your profile.",null);
    }
    private boolean validRoll(String value) { return value!=null && value.length()<=100 && !value.replaceAll("[^a-zA-Z0-9]","").isEmpty(); }
    private void approve(UUID id,String code,String method,String enrollment) {
        if(!validRoll(enrollment)) throw DomainException.badRequest("A readable enrollment number is required.");
        String canonical=code+"|"+enrollment.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]","");
        try {
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
            checks.decision(id,code,"VERIFIED",method,null,hash);
        } catch(java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        catch(DuplicateKeyException ex) { throw DomainException.conflict("This enrollment is already linked to an account."); }
    }
}
