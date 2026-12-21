package com.shelf.api.accounts.web;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.accounts.integration.CollegeProofReader;
import com.shelf.api.accounts.service.CollegeVerification;
import com.shelf.api.common.error.DomainException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.security.Principal;

@RestController
@RequestMapping("/api/account/college-verification")
class CollegeVerificationController {
    private final Accounts accounts;
    private final CollegeVerification verification;
    private final CollegeProofReader reader;
    CollegeVerificationController(Accounts accounts,CollegeVerification verification,CollegeProofReader reader) {
        this.accounts=accounts; this.verification=verification; this.reader=reader;
    }
    record Status(String code,String college,String status,String method,String reason,String suggestedEmail,
                  boolean studentIdAvailable) {}
    @GetMapping Status status(Principal p) {
        var s=verification.state(accounts.current(p).id());
        return new Status(s.code(),s.college(),s.status(),s.method(),s.reason(),s.suggestedEmail(),reader.isAvailable());
    }
    record Email(String email) {}
    record Otp(String otp) {}
    @PostMapping("/email") void email(Principal p,@RequestBody Email body) { verification.issue(accounts.current(p),body.email()); }
    @PostMapping("/confirm") void confirm(Principal p,@RequestBody Otp body) {
        if(body.otp()==null || !body.otp().matches("[0-9]{6}") || !verification.confirm(accounts.current(p).id(),body.otp()))
            throw DomainException.badRequest("Incorrect or expired verification code.");
    }
    @DeleteMapping void reset(Principal p) { verification.reset(accounts.current(p).id()); }
    @PostMapping("/proof") void proof(Principal p,@RequestParam MultipartFile file) throws IOException {
        if(!reader.isAvailable()) throw DomainException.unavailable("Student ID verification is currently unavailable.");
        var id=accounts.current(p).id();
        var state=verification.state(id);
        if(state.code()==null || state.fullName()==null || state.fullName().isBlank()) throw DomainException.badRequest("Save your full name and college in Edit profile first.");
        if(state.status().equals("VERIFIED")) throw DomainException.conflict("Your college is already verified.");
        if(file.isEmpty() || file.getSize()>5*1024*1024) throw DomainException.badRequest("Choose a file up to 5 MiB.");
        byte[] bytes=file.getBytes();
        String signature=java.util.HexFormat.of().formatHex(bytes,0,Math.min(bytes.length,8));
        String mime;
        if(signature.startsWith("255044462d")) mime="application/pdf";
        else if(signature.startsWith("ffd8ff")) mime="image/jpeg";
        else if(signature.equals("89504e470d0a1a0a")) mime="image/png";
        else throw DomainException.badRequest("Choose a PDF, JPEG or PNG.");
        verification.record(id,state,reader.inspect(state.fullName(),state.college(),bytes,mime));
    }
}
