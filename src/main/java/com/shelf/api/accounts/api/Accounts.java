package com.shelf.api.accounts.api;

import java.security.Principal;
import java.util.UUID;

public interface Accounts {
    void replacePhoto(Member member, UUID photo);
    Member current(Principal principal);
    Member verified(Principal principal);
    Member moderator(Principal principal);
}
