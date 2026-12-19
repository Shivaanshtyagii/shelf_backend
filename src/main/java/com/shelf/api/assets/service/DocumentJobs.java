package com.shelf.api.assets.service;

import com.shelf.api.assets.integration.AssetProperties;
import com.shelf.api.assets.repository.DocumentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.IOException;
import java.time.Instant;

@Component
@ConditionalOnProperty(name = "shelf.assets.worker-enabled", matchIfMissing = true)
class DocumentJobs {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentJobs.class);
    private final AssetProperties properties;
    private final DocumentRepository documents;
    private final DocumentProcessor processor;
    private final TaskScheduler scheduler;

    DocumentJobs(TaskScheduler scheduler, AssetProperties properties, DocumentRepository documents, DocumentProcessor processor) {
        this.scheduler = scheduler;
        this.properties = properties;
        this.documents = documents;
        this.processor = processor;
    }

    @TransactionalEventListener
    void onWork(DocumentRepository.WorkAvailable event) {
        // Run outside the committing transaction, after the SQL retry cooldown.
        scheduler.schedule(this::processUploads, Instant.now().plusSeconds(event.retry() ? 31 : 0));
    }

    // Recover missed notifications after a crash. Align maintenance to one wake window.
    @Scheduled(cron = "0 0 */6 * * *")
    synchronized void processUploads() {
        if (!properties.configured()) return;
        for (int i = 0; i < 10; i++) {
            var next = documents.claimWork();
            if (next.isEmpty()) return;
            processor.process(next.get());
        }
        scheduler.schedule(this::processUploads, Instant.now());
    }

    @Scheduled(cron = "0 0 */6 * * *")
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
