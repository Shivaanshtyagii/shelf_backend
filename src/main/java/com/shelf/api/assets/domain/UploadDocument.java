package com.shelf.api.assets.domain;

import java.util.UUID;

public record UploadDocument(UUID id, UUID ownerId, Type documentType, Status uploadStatus, String primaryStorageKey,
                             long totalSizeBytes, String multipartUploadId, Integer pageCount, String sha256Checksum,
                             String previewStorageKey, int previewPageCount, String thumbnailKey, String errorReason,
                             int attempts) {
    public enum Type { PDF, SCANNED_IMAGES }
    public enum Status { INITIATED, UPLOADING, UPLOADED, PROCESSING, READY, FAILED }
    public String previewKey() { return "documents/" + id + "/preview.pdf"; }
    public String coverKey() { return "documents/" + id + "/cover.jpg"; }

    public record Input(UUID documentId, int pageNumber, String storageKey, String mimeType, long sizeBytes,
                        String sha256Checksum, String etag) {
        public String stagingKey() { return "incoming/" + documentId + "/" + pageNumber; }
    }
}
