package com.shelf.api.accounts.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.accounts.api.ProfileCampuses;
import com.shelf.api.accounts.domain.PersonalProfile;
import com.shelf.api.accounts.repository.PersonalProfileRepository;
import com.shelf.api.common.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

@Service
public class PersonalProfileService implements ProfileCampuses {
    private final Accounts accounts;
    private final PersonalProfileRepository profiles;

    PersonalProfileService(Accounts accounts, PersonalProfileRepository profiles) {
        this.accounts = accounts;
        this.profiles = profiles;
    }

    @Override
    public Optional<UUID> campusOf(UUID memberId) {
        return profiles.campusOf(memberId);
    }

    public UUID verifiedCampus(UUID memberId) {
        return profiles.verifiedCampus(memberId).orElseThrow(() -> DomainException.forbidden("Verify your college before creating a campus listing."));
    }

    public PersonalProfile current(Principal principal) {
        return profiles.find(accounts.current(principal).id());
    }

    @Transactional
    public PersonalProfile replace(Principal principal, PersonalProfile profile) {
        var memberId = accounts.current(principal).id();
        if (!profiles.replace(memberId, profile)) {
            throw DomainException.conflict("Your profile changed in another tab. Reload before saving again.");
        }
        return profiles.find(memberId);
    }
}
