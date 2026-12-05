package com.shelf.api.assets.integration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class R2StorageTest {
    private static final AssetProperties CONFIG = new AssetProperties(
            true, "00000000000000000000000000000000", "pilot-test",
            "test-key", "test-secret", "localhost", 3310, 8_000_000_000L, 100_000_000L, java.time.Duration.ofMinutes(10));

    @Test
    void presignsThePrivateR2BucketWithAShortExpiryWithoutContactingCloudflare() throws java.io.IOException {
        var r2 = new R2Storage(CONFIG);
        try {
            var url = r2.link("assets/test-object");
            assertThat(url.getScheme()).isEqualTo("https");
            assertThat(url.getHost()).isEqualTo(CONFIG.r2Account() + ".r2.cloudflarestorage.com");
            assertThat(url.getPath()).isEqualTo("/pilot-test/assets/test-object");
            assertThat(url.getQuery()).contains("X-Amz-Expires=120");
            var put = r2.signPut("incoming/test/1", "image/webp", 1234);
            assertThat(put.getQuery()).contains("X-Amz-Expires=600", "content-length", "content-type");
            var part = r2.signPart("incoming/test/1", "test-upload", 2, 1024);
            assertThat(part.getQuery()).contains("partNumber=2", "uploadId=test-upload", "content-length");
        } finally {
            r2.close();
        }
    }
}
