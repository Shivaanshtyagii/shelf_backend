package com.shelf.api.accounts.domain;


public final class CollegeCheck {
    private CollegeCheck() {}
    public record State(String code,String college,String fullName,String status,String method,String reason,String suggestedEmail) {}
}
