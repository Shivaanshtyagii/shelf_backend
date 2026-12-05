package com.shelf.api.assets.service;

import com.shelf.api.assets.integration.AssetProperties;
import com.shelf.api.assets.repository.DocumentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
class DocumentJobs {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentJobs.class);
    private final AssetProperties properties;
    private final DocumentRepository documents;
    private final DocumentProcessor processor;

    DocumentJobs(AssetProperties properties, DocumentRepository documents, DocumentProcessor processor) {
        this.properties = properties;
        this.documents = documents;
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${shelf.assets.processing-delay:PT2S}")
    void processUploads() {
        if (properties.configured()) documents.claimWork().ifPresent(processor::process);
    }

    @Scheduled(fixedDelayString = "PT15M")
    void cleanup() {
        if (!properties.configured()) return;
        for (var id : documents.cleanupCandidates()) {
            try {
                processor.cleanup(id);
            } catch (IOException ex) {
                LOG.warn("Document cleanup will retry for {}", id, ex);
            }
        }
    }
}
