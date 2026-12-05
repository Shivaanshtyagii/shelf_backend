package com.shelf.api.assets.api;

import java.net.URI;
import java.util.List;
import java.util.UUID;

public record DocumentView(UUID id, String type, String status, long totalSizeBytes, Integer pageCount,
                           String sha256Checksum, String errorReason, URI originalUrl, URI thumbnailUrl,
                           URI previewUrl, int previewPageCount, List<Page> pages) {
    public record Page(int pageNumber, String mimeType, long sizeBytes, String sha256Checksum, URI originalUrl) {}
}
