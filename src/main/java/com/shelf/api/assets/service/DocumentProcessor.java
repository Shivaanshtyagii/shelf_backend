package com.shelf.api.assets.service;

import com.shelf.api.assets.domain.UploadDocument;
import com.shelf.api.assets.domain.UploadDocument.Input;
import com.shelf.api.assets.domain.UploadDocument.Type;
import com.shelf.api.assets.integration.MalwareScanner;
import com.shelf.api.assets.integration.PrivateStorage;
import com.shelf.api.assets.repository.AssetRepository;
import com.shelf.api.assets.repository.DocumentRepository;
import com.shelf.api.common.error.DomainException;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class DocumentProcessor {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentProcessor.class);
    private final PrivateStorage storage;
    private final MalwareScanner scanner;
    private final DocumentRepository documents;
    private final AssetRepository assets;

    DocumentProcessor(PrivateStorage storage, MalwareScanner scanner, DocumentRepository documents, AssetRepository assets) {
        this.storage = storage;
        this.scanner = scanner;
        this.documents = documents;
        this.assets = assets;
    }

    @Transactional
    public void process(UUID id) {
        var job = documents.lockWork(id);
        if (job.isEmpty()) return;
        var doc = job.get();
        if (doc.attempts() > 3) {
            documents.processingError(id, false, "Document processing was interrupted repeatedly.");
            return;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("shelf-document-");
            prepare(doc, dir);
        } catch (DomainException ex) {
            documents.processingError(id, false, ex.getMessage());
        } catch (IOException ex) {
            LOG.warn("Document {} processing I/O failed on attempt {}", id, doc.attempts(), ex);
            documents.processingError(id, doc.attempts() < 3, "Document processing failed. Try uploading again.");
        } finally {
            if (dir != null) deleteTemporary(dir);
        }
    }

    private void prepare(UploadDocument doc, Path dir) throws IOException {
        var inputs = documents.inputs(doc.id());
        var pdf = dir.resolve("original.pdf");
        var preview = dir.resolve("preview.pdf");
        var cover = dir.resolve("cover.jpg");
        String digest;
        long derivedBytes = 0;
        if (doc.documentType() == Type.SCANNED_IMAGES) {
            assemble(inputs, pdf, dir.resolve("page"));
            derivedBytes = Files.size(pdf);
            digest = checksum(pdf);
        } else if (inputs.isEmpty()) {
            // Legacy uploads already passed malware screening before publication.
            storage.fetch(doc.primaryStorageKey(), null, pdf);
            digest = checksum(pdf);
        } else {
            digest = fetchVerified(inputs.getFirst(), pdf);
        }
        int pages;
        try {
            pages = DocumentPreview.generate(pdf, preview, cover);
        } catch (IOException | IllegalArgumentException ex) {
            throw DomainException.badRequest("The PDF could not be opened or rendered.");
        }
        if (!inputs.isEmpty()) storage.put(doc.primaryStorageKey(), "application/pdf", pdf);
        storage.put(doc.previewKey(), "application/pdf", preview);
        storage.put(doc.coverKey(), "image/jpeg", cover);
        derivedBytes += Files.size(preview) + Files.size(cover);
        if (!assets.publish(doc.id(), doc.ownerId(), derivedBytes)) {
            throw DomainException.conflict("The storage limit has been reached.");
        }
        documents.ready(doc, pages, digest);
    }

    private void assemble(List<Input> inputs, Path pdf, Path page) throws IOException {
        try (var assembled = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
            for (var input : inputs) {
                fetchVerified(input, page);
                var image = readScan(page, input.mimeType());
                try {
                    DocumentPreview.addPage(assembled, image);
                } finally {
                    image.flush();
                }
                storage.put(input.storageKey(), input.mimeType(), page);
                Files.delete(page);
            }
            assembled.save(pdf.toFile());
        }
    }

    private static BufferedImage readScan(Path file, String type) {
        try {
            return DocumentValidator.scanPage(file, type);
        } catch (IOException | IllegalArgumentException ex) {
            throw DomainException.badRequest("A scan page could not be decoded.");
        }
    }

    private String fetchVerified(Input input, Path destination) throws IOException {
        storage.fetch(input.stagingKey(), input.etag(), destination);
        if (Files.size(destination) != input.sizeBytes()) throw DomainException.badRequest("The uploaded size changed.");
        String hash = checksum(destination);
        if (input.sha256Checksum() != null && !hash.equals(input.sha256Checksum())) {
            throw DomainException.badRequest("An uploaded file failed SHA-256 verification.");
        }
        if (!scanner.clean(destination)) throw DomainException.badRequest("An uploaded file failed malware screening.");
        documents.verifiedInput(input, hash);
        return hash;
    }

    private static String checksum(Path path) throws IOException {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(Files.newInputStream(path), digest)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void deleteTemporary(Path dir) {
        try (var files = Files.newDirectoryStream(dir)) {
            for (var file : files) Files.deleteIfExists(file);
            Files.delete(dir);
        } catch (IOException ex) {
            LOG.warn("Could not delete document processing directory {}", dir, ex);
        }
    }

    @Transactional(rollbackFor = IOException.class)
    public void cleanup(UUID id) throws IOException {
        var locked = documents.lockForCleanup(id);
        if (locked.isEmpty()) return;
        var doc = locked.get();
        boolean remove = documents.abandoned(id);
        if (!remove && !documents.stagingExpired(id)) return;
        var inputs = documents.inputs(id);
        if (doc.multipartUploadId() != null) storage.abortMultipartUpload(inputs.getFirst().stagingKey(), doc.multipartUploadId());
        for (var input : inputs) {
            storage.delete(input.stagingKey());
            if (remove && !input.storageKey().equals(doc.primaryStorageKey())) storage.delete(input.storageKey());
        }
        if (remove) {
            storage.delete(doc.primaryStorageKey());
            storage.delete(doc.previewKey());
            storage.delete(doc.coverKey());
            documents.delete(id);
        } else {
            documents.clearedStaging(id);
        }
    }
}
