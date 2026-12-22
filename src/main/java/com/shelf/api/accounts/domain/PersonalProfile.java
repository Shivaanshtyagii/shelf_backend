package com.shelf.api.accounts.domain;

import jakarta.validation.constraints.*;

public record PersonalProfile(
        @Size(max = 160) String fullName,
        @Email @Size(max = 254) String contactEmail,
        @Pattern(regexp = "\\+[1-9][0-9]{6,14}", message = "Use a country code followed by digits.") String mobileNumber,
        @Size(max = 200) String collegeName,
        @Pattern(regexp = "[CUS]-[0-9]+") @Size(max = 20) String collegeCode,
        @Size(max = 120) String course,
        @Size(max = 160) String specialisation,
        @Min(1) @Max(99) Integer semester,
        @Min(1) @Max(99) Integer studyYear,
        @Min(1900) @Max(2200) Integer graduationYear,
        @Size(max = 2000) String about,
        Boolean shareBio,
        Boolean shareAcademics,
        Boolean shareContactEmail,
        @NotNull @PositiveOrZero Long profileVersion) {
    public PersonalProfile {
        fullName = optional(fullName);
        contactEmail = optional(contactEmail);
        mobileNumber = optional(mobileNumber);
        collegeName = optional(collegeName);
        course = optional(course);
        specialisation = optional(specialisation);
        about = optional(about);
    }

    private static String optional(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
