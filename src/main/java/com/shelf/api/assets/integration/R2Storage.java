package com.shelf.api.assets.integration;

import com.shelf.api.common.error.DomainException;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.IntStream;

@Component
class R2Storage implements PrivateStorage {
    private final String bucket;
    private final Duration uploadTtl;
    private final S3Client client;
    private final S3Presigner presigner;

    R2Storage(AssetProperties properties) {
        bucket = properties.r2Bucket();
        uploadTtl = properties.uploadUrlTtl();
        if (!properties.configured()) {
            client = null;
            presigner = null;
            return;
        }
        var endpoint = URI.create("https://" + properties.r2Account() + ".r2.cloudflarestorage.com");
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(properties.r2KeyId(), properties.r2Secret()));
        var options = S3Configuration.builder().pathStyleAccessEnabled(true).build();
        client = S3Client.builder().endpointOverride(endpoint).credentialsProvider(credentials)
                .region(Region.of("auto")).serviceConfiguration(options)
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofMinutes(5))
                        .apiCallAttemptTimeout(Duration.ofMinutes(2))).build();
        presigner = S3Presigner.builder().endpointOverride(endpoint).credentialsProvider(credentials)
                .region(Region.of("auto")).serviceConfiguration(options).build();
    }

    @Override
    public void put(String key, String contentType, Path file) throws IOException {
        try {
            client.putObject(req -> req.bucket(bucket).key(key).contentType(contentType)
                    .cacheControl("private, no-store").contentDisposition(disposition(contentType, key)), RequestBody.fromFile(file));
        } catch (SdkException ex) {
            throw new IOException("Private storage upload failed.", ex);
        }
    }

    @Override
    public void delete(String key) throws IOException {
        try {
            client.deleteObject(req -> req.bucket(bucket).key(key));
        } catch (SdkException ex) {
            throw new IOException("Private storage deletion failed.", ex);
        }
    }

    @Override
    public URI link(String key) throws IOException {
        return signRead(GetObjectRequest.builder().bucket(bucket).key(key).build());
    }

    @Override
    public URI inlineLink(String key) throws IOException {
        return signRead(GetObjectRequest.builder().bucket(bucket).key(key).responseContentDisposition("inline").build());
    }

    @Override
    public URI downloadLink(String key) throws IOException {
        return signRead(GetObjectRequest.builder().bucket(bucket).key(key).responseContentDisposition("attachment").build());
    }

    private URI signRead(GetObjectRequest request) throws IOException {
        try {
            return URI.create(presigner.presignGetObject(builder -> builder.signatureDuration(Duration.ofMinutes(2))
                    .getObjectRequest(request)).url().toExternalForm());
        } catch (SdkException ex) {
            throw new IOException("Private storage link generation failed.", ex);
        }
    }

    @Override
    public URI signPut(String key, String type, long bytes) throws IOException {
        return call(() -> URI.create(presigner.presignPutObject(p -> p.signatureDuration(uploadTtl)
                .putObjectRequest(r -> r.bucket(bucket).key(key).contentType(type).contentLength(bytes)))
                .url().toExternalForm()));
    }

    @Override
    public String createMultipartUpload(String key, String type) throws IOException {
        return call(() -> client.createMultipartUpload(r -> r.bucket(bucket).key(key).contentType(type)).uploadId());
    }

    @Override
    public URI signPart(String key, String uploadId, int number, long bytes) throws IOException {
        return call(() -> URI.create(presigner.presignUploadPart(p -> p.signatureDuration(uploadTtl)
                .uploadPartRequest(r -> r.bucket(bucket).key(key).uploadId(uploadId).partNumber(number).contentLength(bytes)))
                .url().toExternalForm()));
    }

    @Override
    public void completeMultipartUpload(String key, String uploadId, List<String> etags) throws IOException {
        var parts = IntStream.range(0, etags.size()).mapToObj(i -> CompletedPart.builder()
                .partNumber(i + 1).eTag(etags.get(i)).build()).toList();
        call(() -> client.completeMultipartUpload(r -> r.bucket(bucket).key(key).uploadId(uploadId)
                .multipartUpload(m -> m.parts(parts))));
    }

    @Override
    public void abortMultipartUpload(String key, String uploadId) throws IOException {
        call(() -> {
            try {
                return client.abortMultipartUpload(r -> r.bucket(bucket).key(key).uploadId(uploadId));
            } catch (S3Exception ex) {
                if (ex.statusCode() == 404) return null;
                throw ex;
            }
        });
    }

    @Override
    public Optional<Metadata> headObject(String key) throws IOException {
        return call(() -> {
            try {
                var head = client.headObject(r -> r.bucket(bucket).key(key));
                return Optional.of(new Metadata(head.contentLength(), head.contentType(), head.eTag()));
            } catch (S3Exception ex) {
                if (ex.statusCode() == 404) return Optional.empty();
                throw ex;
            }
        });
    }

    @Override
    public void fetch(String key, String etag, Path destination) throws IOException {
        call(() -> client.getObject(r -> r.bucket(bucket).key(key).ifMatch(etag), destination));
    }

    private static <T> T call(Supplier<T> operation) throws IOException {
        try {
            return operation.get();
        } catch (S3Exception ex) {
            if (ex.statusCode() == 412) throw DomainException.conflict("The uploaded object was replaced. Start a new upload.");
            if (ex.awsErrorDetails() != null && List.of("InvalidPart", "InvalidPartOrder", "EntityTooSmall", "NoSuchUpload")
                    .contains(ex.awsErrorDetails().errorCode())) {
                throw DomainException.conflict("The multipart upload or its part receipts are invalid.");
            }
            throw new IOException("Private storage request failed.", ex);
        } catch (SdkException ex) {
            throw new IOException("Private storage request failed.", ex);
        }
    }

    private static String disposition(String contentType, String key) {
        return contentType.equals("application/pdf") && !key.endsWith("/preview.pdf") ? "attachment; filename=notes.pdf" : "inline";
    }

    @PreDestroy
    void close() {
        if (client != null) {
            presigner.close();
            client.close();
        }
    }
}
