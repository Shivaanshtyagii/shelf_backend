package com.shelf.api.assets.integration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("shelf.assets")
public record AssetProperties(boolean enabled, String r2Account, String r2Bucket, String r2KeyId, String r2Secret,
                       String clamavHost, int clamavPort, long accountBytes, long userBytes,
                       @DefaultValue("10m") Duration uploadUrlTtl) {
    public static final long PART_BYTES = 8L << 20;
    public static final long DOCUMENT_BYTES = 256L << 20;
    public static final long IMAGE_BYTES = 16L << 20;
    public static final int MAX_PAGES = 200;
    public AssetProperties {
        if (uploadUrlTtl.toSeconds() < 1 || uploadUrlTtl.compareTo(Duration.ofMinutes(15)) > 0) {
            throw new IllegalArgumentException("Upload URL lifetime must be between one second and fifteen minutes.");
        }
    }

    public boolean configured() {
        return enabled && text(r2Account) && text(r2Bucket) && text(r2KeyId)
                && text(r2Secret) && text(clamavHost) && clamavPort > 0;
    }

    private static boolean text(String value) { return value != null && !value.isBlank(); }
}
