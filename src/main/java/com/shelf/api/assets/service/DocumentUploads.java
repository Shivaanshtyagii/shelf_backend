package com.shelf.api.assets.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.api.Assets.Kind;
import com.shelf.api.assets.api.DocumentView;
import com.shelf.api.assets.api.Documents;
import com.shelf.api.assets.domain.UploadDocument;
import com.shelf.api.assets.domain.UploadDocument.Input;
import com.shelf.api.assets.domain.UploadDocument.Status;
import com.shelf.api.assets.domain.UploadDocument.Type;
import com.shelf.api.assets.integration.AssetProperties;
import com.shelf.api.assets.integration.PrivateStorage;
import com.shelf.api.assets.repository.AssetRepository;
import com.shelf.api.assets.repository.DocumentRepository;
import com.shelf.api.common.error.DomainException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.shelf.api.assets.integration.AssetProperties.*;

@Service
public class DocumentUploads implements Documents {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentUploads.class);

    public record FileSpec(@NotBlank String mimeType, @Positive long sizeBytes,
                           @Pattern(regexp = "[0-9a-f]{64}") String sha256Checksum) {}
    public record Manifest(@NotNull Type type, @NotEmpty @Size(max = MAX_PAGES) List<@NotNull @Valid FileSpec> files, @Valid com.shelf.api.common.moderation.ClientModerationSignal clientModerationSignals) {}
    public record Session(UUID id, Status status) {}
    public record Target(int partNumber, long offset, long sizeBytes, URI url) {}
    public record UploadPlan(boolean multipart, String contentType, long expiresInSeconds, List<Target> targets) {}

    private final Accounts accounts;
    private final AssetProperties properties;
    private final AssetRepository assets;
    private final DocumentRepository documents;
    private final PrivateStorage storage;

    DocumentUploads(Accounts accounts, AssetProperties properties, AssetRepository assets,
                    DocumentRepository documents, PrivateStorage storage) {
        this.accounts = accounts;
        this.properties = properties;
        this.assets = assets;
        this.documents = documents;
        this.storage = storage;
    }

    @Transactional
    public Session initiate(Principal principal, Manifest manifest) {
        var owner = accounts.current(principal).id();
        requireConfigured();
        boolean pdf = manifest.type() == Type.PDF;
        if (pdf && manifest.files().size() != 1) throw DomainException.badRequest("Choose one PDF.");
        var id = UUID.randomUUID();
        var primary = "documents/" + id + "/original.pdf";
        var inputs = new ArrayList<Input>();
        long total = 0;
        for (var file : manifest.files()) {
            DocumentValidator.checkUpload(manifest.type(), file.mimeType(), file.sizeBytes());
            total += file.sizeBytes();
            if (total > DOCUMENT_BYTES) throw DomainException.badRequest("A document can contain up to 256 MiB.");
            int page = inputs.size() + 1;
            String key = pdf ? primary : "documents/" + id + "/pages/" + page;
            inputs.add(new Input(id, page, key, file.mimeType(), file.sizeBytes(), file.sha256Checksum(), null));
        }
        if (!assets.reserve(id, owner, primary, "application/pdf", total, Kind.PDF)) {
            throw DomainException.conflict("The storage limit has been reached.");
        }
        documents.insert(id, manifest.type(), primary, total, inputs);
        if(manifest.clientModerationSignals()!=null) assets.clientSignals(id, tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(manifest.clientModerationSignals()));
        return new Session(id, Status.INITIATED);
    }

    @Transactional
    public UploadPlan sign(Principal principal, UUID id, int number) {
        var doc = owned(principal, id);
        var input = input(id, number);
        if (input.etag() != null || doc.uploadStatus() != Status.INITIATED && doc.uploadStatus() != Status.UPLOADING) {
            throw DomainException.conflict("This input is already closed.");
        }
        try {
            boolean multipart = multipart(doc, input);
            String uploadId = doc.multipartUploadId();
            if (multipart && uploadId == null) uploadId = beginMultipart(input);
            var targets = new ArrayList<Target>();
            for (long offset = 0; offset < input.sizeBytes();) {
                int part = targets.size() + 1;
                long bytes = multipart ? Math.min(input.sizeBytes() - offset, PART_BYTES) : input.sizeBytes();
                URI url = multipart ? storage.signPart(input.stagingKey(), uploadId, part, bytes)
                        : storage.signPut(input.stagingKey(), input.mimeType(), bytes);
                targets.add(new Target(part, offset, bytes, url));
                offset += bytes;
            }
            documents.signed(input, uploadId, properties.uploadUrlTtl().toSeconds());
            return new UploadPlan(multipart, input.mimeType(), properties.uploadUrlTtl().toSeconds(), targets);
        } catch (IOException ex) {
            throw unavailable();
        }
    }

    private String beginMultipart(Input input) throws IOException {
        String key = input.stagingKey();
        String uploadId = storage.createMultipartUpload(key, input.mimeType());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) return;
                try {
                    storage.abortMultipartUpload(key, uploadId);
                } catch (IOException ex) {
                    LOG.warn("Multipart cleanup deferred to bucket lifecycle for document {}", input.documentId(), ex);
                }
            }
        });
        return uploadId;
    }

    @Transactional
    public Session complete(Principal principal, UUID id, int number, List<String> etags) {
        var doc = owned(principal, id);
        var input = input(id, number);
        if (input.etag() != null) return new Session(id, doc.uploadStatus());
        if (doc.uploadStatus() != Status.UPLOADING) throw DomainException.conflict("Request upload URLs first.");
        try {
            var head = storage.headObject(input.stagingKey());
            if (multipart(doc, input)) {
                if (doc.multipartUploadId() == null || etags.size() != Math.ceilDiv(input.sizeBytes(), PART_BYTES)) {
                    throw DomainException.badRequest("Provide one ETag per part, in part-number order.");
                }
                // A previous completion may have reached R2 before the database transaction committed.
                if (head.isEmpty()) {
                    storage.completeMultipartUpload(input.stagingKey(), doc.multipartUploadId(), etags);
                    head = storage.headObject(input.stagingKey());
                }
            } else if (!etags.isEmpty()) {
                throw DomainException.badRequest("Only multipart uploads take part receipts.");
            }
            var object = head.orElseThrow(() -> DomainException.conflict("Upload the file before completing it."));
            if (object.bytes() != input.sizeBytes() || !input.mimeType().equals(object.contentType())) {
                throw DomainException.badRequest("The stored size or content type differs from the upload declaration.");
            }
            documents.uploaded(input, object.etag());
            return new Session(id, documents.find(id, doc.ownerId()).orElseThrow().uploadStatus());
        } catch (IOException ex) {
            throw unavailable();
        }
    }

    private boolean multipart(UploadDocument doc, Input input) {
        return doc.documentType() == Type.PDF && input.sizeBytes() > PART_BYTES;
    }

    private UploadDocument owned(Principal principal, UUID id) {
        var owner = accounts.current(principal).id();
        requireConfigured();
        return documents.forUpload(id, owner).orElseThrow(() -> DomainException.missing("Document unavailable."));
    }

    private Input input(UUID id, int number) {
        return documents.input(id, number).orElseThrow(() -> DomainException.missing("Upload input unavailable."));
    }

    @Override
    public DocumentView view(UUID id, UUID owner) {
        requireConfigured();
        var doc = documents.find(id, owner).orElseThrow(() -> DomainException.missing("Document unavailable."));
        boolean ready = doc.uploadStatus() == Status.READY;
        var pages = new ArrayList<DocumentView.Page>();
        try {
            if (ready && doc.documentType() == Type.SCANNED_IMAGES) {
                for (var page : documents.inputs(id)) {
                    pages.add(new DocumentView.Page(page.pageNumber(), page.mimeType(), page.sizeBytes(),
                            page.sha256Checksum(), storage.link(page.storageKey())));
                }
            }
            return new DocumentView(id, doc.documentType().name(), doc.uploadStatus().name(), doc.totalSizeBytes(),
                    doc.pageCount(), doc.sha256Checksum(), doc.errorReason(), ready ? storage.link(doc.primaryStorageKey()) : null,
                    ready ? storage.link(doc.thumbnailKey()) : null, ready ? storage.link(doc.previewStorageKey()) : null,
                    doc.previewPageCount(), pages);
        } catch (IOException ex) {
            throw unavailable();
        }
    }

    @Override
    public URI preview(UUID id, UUID owner, boolean cover) {
        requireConfigured();
        var doc = documents.find(id, owner).filter(row -> row.uploadStatus() == Status.READY)
                .orElseThrow(() -> DomainException.missing("Preview unavailable."));
        var key = cover ? doc.thumbnailKey() : doc.previewStorageKey();
        if (key == null) throw DomainException.missing("Preview unavailable.");
        try {
            return storage.inlineLink(key);
        } catch (IOException ex) {
            throw unavailable();
        }
    }

    private void requireConfigured() {
        if (!properties.configured()) throw DomainException.unavailable("Cloud uploads and downloads are disabled.");
    }

    private DomainException unavailable() {
        return DomainException.unavailable("Cloud storage is temporarily unavailable.");
    }
}
