package com.shelf.api.assets.repository;

import com.shelf.api.assets.domain.UploadDocument;
import com.shelf.api.assets.domain.UploadDocument.Input;
import com.shelf.api.assets.domain.UploadDocument.Type;
import org.springframework.jdbc.core.namedparam.BeanPropertySqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import org.springframework.context.ApplicationEventPublisher;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class DocumentRepository {
    private static final String SELECT = """
            select d.*, f.owner_id from assets.document d join assets.file f on f.id = d.id
            """;
    private final JdbcClient db;
    private final NamedParameterJdbcTemplate batch;

    private final ApplicationEventPublisher events;

    DocumentRepository(ApplicationEventPublisher events, JdbcClient db, NamedParameterJdbcTemplate batch) {
        this.events = events;
        this.db = db;
        this.batch = batch;
    }

    public void insert(UUID id, Type type, String key, long bytes, List<Input> inputs) {
        db.sql("""
                insert into assets.document(id, document_type, upload_status, primary_storage_key, total_size_bytes)
                values (:id, :type, 'INITIATED', :key, :bytes)
                """).param("id", id).param("type", type.name()).param("key", key).param("bytes", bytes).update();
        batch.batchUpdate("""
                insert into assets.document_input(document_id, page_number, storage_key, mime_type, size_bytes, sha256_checksum)
                values (:documentId, :pageNumber, :storageKey, :mimeType, :sizeBytes, :sha256Checksum)
                """, inputs.stream().map(BeanPropertySqlParameterSource::new).toArray(BeanPropertySqlParameterSource[]::new));
    }

    public Optional<UploadDocument> find(UUID id, UUID owner) {
        return db.sql(SELECT + " where d.id = :id and f.owner_id = :owner")
                .param("id", id).param("owner", owner).query(UploadDocument.class).optional();
    }

    public Optional<UploadDocument> forUpload(UUID id, UUID owner) {
        return db.sql(SELECT + """
                where d.id = :id and f.owner_id = :owner and upload_status in ('INITIATED','UPLOADING')
                for update of d
                """).param("id", id).param("owner", owner).query(UploadDocument.class).optional()
                .or(() -> find(id, owner));
    }

    public List<Input> inputs(UUID id) {
        return db.sql("select * from assets.document_input where document_id = :id order by page_number")
                .param("id", id).query(Input.class).list();
    }

    public Optional<Input> input(UUID id, int number) {
        return db.sql("select * from assets.document_input where document_id = :id and page_number = :n")
                .param("id", id).param("n", number).query(Input.class).optional();
    }

    public void signed(Input input, String multipartId, long ttlSeconds) {
        db.sql("""
                update assets.document set upload_status = 'UPLOADING', multipart_upload_id = :multipart,
                    staging_expires_at = now() + (:ttl * interval '1 second'), updated_at = now() where id = :id
                """).param("id", input.documentId()).param("multipart", multipartId).param("ttl", ttlSeconds).update();
        db.sql("update assets.document_input set upload_status = 'UPLOADING' where document_id = :id and page_number = :n")
                .param("id", input.documentId()).param("n", input.pageNumber()).update();
    }

    public record WorkAvailable(boolean retry) {}

    public void uploaded(Input input, String etag) {
        db.sql("""
                update assets.document_input set upload_status = 'UPLOADED', etag = :etag
                where document_id = :id and page_number = :n
                """).param("id", input.documentId()).param("n", input.pageNumber()).param("etag", etag).update();
        boolean queued = db.sql("""
                update assets.document set updated_at = now(), multipart_upload_id = null,
                    upload_status = case when exists (select 1 from assets.document_input where document_id = :id
                        and etag is null) then 'UPLOADING' else 'UPLOADED' end where id = :id
                returning upload_status = 'UPLOADED'
                """).param("id", input.documentId()).query(Boolean.class).single();
        if (queued) events.publishEvent(new WorkAvailable(false));
    }

    public Optional<UUID> claimWork() {
        return db.sql("""
                update assets.document set upload_status = 'PROCESSING', updated_at = now(), attempts = attempts + 1
                where id = (select id from assets.document where
                    (upload_status = 'UPLOADED' and (attempts = 0 or updated_at < now() - interval '30 seconds'))
                    or (upload_status = 'PROCESSING' and updated_at < now() - interval '10 minutes')
                    order by updated_at limit 1 for update skip locked)
                returning id
                """).query(UUID.class).optional();
    }

    public Optional<UploadDocument> lockWork(UUID id) {
        return db.sql(SELECT + " where d.id = :id and upload_status = 'PROCESSING' for update of d skip locked")
                .param("id", id).query(UploadDocument.class).optional();
    }

    public void verifiedInput(Input input, String digest) {
        db.sql("update assets.document_input set sha256_checksum = :hash where document_id = :id and page_number = :n")
                .param("hash", digest).param("id", input.documentId()).param("n", input.pageNumber()).update();
    }

    public void ready(UploadDocument doc, int pages, String digest) {
        db.sql("""
                update assets.document set upload_status = 'READY', page_count = :pages, sha256_checksum = :digest,
                    preview_storage_key = :preview, preview_page_count = least(:pages, 5), thumbnail_key = :cover,
                    updated_at = now(), error_reason = null where id = :id
                """).param("id", doc.id()).param("pages", pages).param("digest", digest)
                .param("preview", doc.previewKey()).param("cover", doc.coverKey()).update();
    }

    public void processingError(UUID id, boolean retry, String reason) {
        db.sql("update assets.document set upload_status = :status, updated_at = now(), error_reason = :reason where id = :id")
                .param("id", id).param("status", retry ? "UPLOADED" : "FAILED").param("reason", retry ? null : reason).update();
        if (retry) events.publishEvent(new WorkAvailable(true));
    }

    public List<UUID> cleanupCandidates() {
        return db.sql("""
                select d.id from assets.document d join assets.file f on f.id = d.id where
                  (d.upload_status in ('READY','FAILED') and staging_expires_at <= now()) or
                  (not claimed and d.upload_status not in ('UPLOADED','PROCESSING')
                    and greatest(f.created_at, d.updated_at) < now() - interval '24 hours')
                order by d.updated_at limit 50
                """).query(UUID.class).list();
    }

    public Optional<UploadDocument> lockForCleanup(UUID id) {
        return db.sql(SELECT + """
                where d.id = :id and d.upload_status not in ('UPLOADED','PROCESSING')
                for update of d, f skip locked
                """).param("id", id).query(UploadDocument.class).optional();
    }

    public boolean abandoned(UUID id) {
        return db.sql("""
                select exists(select 1 from assets.file f join assets.document d on f.id = d.id where d.id = :id
                    and not f.claimed and greatest(f.created_at, d.updated_at) < now() - interval '24 hours')
                """).param("id", id).query(Boolean.class).single();
    }

    public boolean stagingExpired(UUID id) {
        return db.sql("""
                select exists(select 1 from assets.document where id = :id and upload_status in ('READY','FAILED')
                    and staging_expires_at <= now())
                """).param("id", id).query(Boolean.class).single();
    }

    public void clearedStaging(UUID id) {
        db.sql("update assets.document set staging_expires_at = null where id = :id").param("id", id).update();
    }

    public void delete(UUID id) {
        db.sql("delete from assets.file where id = :id and not claimed").param("id", id).update();
    }
}
