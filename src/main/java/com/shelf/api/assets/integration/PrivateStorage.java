package com.shelf.api.assets.integration;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public interface PrivateStorage {
    record Metadata(long bytes, String contentType, String etag) {}

    void put(String key, String contentType, Path file) throws IOException;
    void delete(String key) throws IOException;
    URI inlineLink(String key) throws IOException;
    URI link(String key) throws IOException;
    URI downloadLink(String key) throws IOException;
    URI signPut(String key, String type, long bytes) throws IOException;
    String createMultipartUpload(String key, String type) throws IOException;
    URI signPart(String key, String uploadId, int number, long bytes) throws IOException;
    void completeMultipartUpload(String key, String uploadId, List<String> etags) throws IOException;
    void abortMultipartUpload(String key, String uploadId) throws IOException;
    Optional<Metadata> headObject(String key) throws IOException;
    void fetch(String key, String etag, Path destination) throws IOException;
}
