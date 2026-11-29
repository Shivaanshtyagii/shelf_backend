package com.shelf.api.accounts.web;

import com.shelf.api.accounts.domain.PersonalProfile;
import com.shelf.api.accounts.service.PersonalProfileService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/account/profile")
class PersonalProfileController {
    private final PersonalProfileService profiles;

    PersonalProfileController(PersonalProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    PersonalProfile current(Principal principal) {
        return profiles.current(principal);
    }

    @PutMapping
    PersonalProfile replace(Principal principal, @Valid @RequestBody PersonalProfile profile) {
        return profiles.replace(principal, profile);
    }
}
