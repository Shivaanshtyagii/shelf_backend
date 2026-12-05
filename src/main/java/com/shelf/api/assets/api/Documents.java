package com.shelf.api.assets.api;

import java.net.URI;
import java.util.UUID;

public interface Documents {
    DocumentView view(UUID documentId, UUID authorizedOwner);
    URI preview(UUID documentId, UUID authorizedOwner, boolean cover);
}
