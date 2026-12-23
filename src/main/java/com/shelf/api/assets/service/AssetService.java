package com.shelf.api.assets.service;

import com.shelf.api.accounts.api.Accounts;
import com.shelf.api.assets.api.Assets;
import com.shelf.api.assets.api.UploadedAssetResponse;
import com.shelf.api.assets.integration.AssetProperties;
import com.shelf.api.assets.integration.MalwareScanner;
import com.shelf.api.assets.integration.PrivateStorage;
import com.shelf.api.assets.repository.AssetRepository;
import com.shelf.api.common.error.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.Principal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Semaphore;

@Service
@EnableConfigurationProperties(AssetProperties.class)
public class AssetService implements Assets {
    private static final long PDF_BYTES = 25_000_000;
    private static final long PHOTO_BYTES = 8_000_000;
    private static final Logger LOG = LoggerFactory.getLogger(AssetService.class);
    private final Accounts accounts;
    private final AssetProperties properties;
    private final AssetRepository files;
    private final PrivateStorage storage;
    private final MalwareScanner scanner;
    private final DocumentValidator validator;
    private final PhotoModeration photoModeration;
    @org.springframework.beans.factory.annotation.Value("${shelf.content-moderation.enabled:true}")
    private boolean moderationEnabled;
    private final Semaphore uploadSlots = new Semaphore(2);

    AssetService(Accounts accounts, AssetProperties properties, AssetRepository files, PrivateStorage storage,
                 MalwareScanner scanner, DocumentValidator validator, PhotoModeration photoModeration) {
        this.accounts = accounts;
        this.properties = properties;
        this.files = files;
        this.storage = storage;
        this.scanner = scanner;
        this.validator = validator;
        this.photoModeration = photoModeration;
    }

    @Override
    public boolean configured() { return properties.configured(); }

    public UploadedAssetResponse upload(Principal principal, Kind kind, InputStream source, long size) throws IOException {
        var owner = accounts.current(principal).id();
        if (!configured()) throw DomainException.unavailable("Cloud uploads and downloads are disabled.");
        var limit = kind == Kind.PDF ? PDF_BYTES : PHOTO_BYTES;
        if (size <= 0 || size > limit) throw DomainException.badRequest("The file is empty or too large.");
        if (!uploadSlots.tryAcquire()) throw DomainException.unavailable("Uploads are busy. Try again in a moment.");

        Path temp = null;
        Path photo = null;
        try {
            temp = Files.createTempFile("shelf-upload-", ".incoming");
            try (var output = Files.newOutputStream(temp)) {
                var buffer = new byte[8192];
                long received = 0;
                for (int count; (count = source.read(buffer)) != -1;) {
                    received += count;
                    if (received > size) throw DomainException.badRequest("The file exceeds its declared size.");
                    output.write(buffer, 0, count);
                }
                if (received != size) throw DomainException.badRequest("The upload is incomplete.");
            }
            scan(temp);
            if (kind == Kind.PHOTO) photo = Files.createTempFile("shelf-photo-", ".image");
            DocumentValidator.Validated validated;
            try {
                validated = validator.prepare(temp, photo, kind);
            } catch (IOException ex) {
                throw DomainException.badRequest("The file could not be read as the selected type.");
            }
            var bytes = Files.size(validated.file());
            if (bytes == 0 || bytes > limit) throw DomainException.badRequest("The prepared file exceeds the upload limit.");
            if (photo != null) scan(photo);
            var id = UUID.randomUUID();
            var key = "assets/" + id;
            if (!files.reserve(id, owner, key, validated.mediaType(), bytes, kind)) {
                throw DomainException.conflict("The storage limit has been reached.");
            }
            try {
                storage.put(key, validated.mediaType(), validated.file());
            } catch (IOException ex) {
                files.finish(id, false);
                throw DomainException.unavailable("Cloud storage is temporarily unavailable.");
            }
            files.finish(id, true);
            return new UploadedAssetResponse(id, kind, bytes);
        } finally {
            deleteTemporary(photo);
            deleteTemporary(temp);
            uploadSlots.release();
        }
    }

    public void recordClientSignals(UUID asset, String signals) { files.clientSignals(asset, signals); }

    private void scan(Path file) {
        try {
            if (!scanner.clean(file)) throw DomainException.badRequest("The file did not pass malware screening.");
        } catch (IOException ex) {
            throw DomainException.unavailable("The malware scanner is temporarily unavailable.");
        }
    }

    private void deleteTemporary(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            LOG.warn("A temporary upload could not be deleted.");
        }
    }

    @Override
    public void claim(UUID id, UUID owner, Kind kind) {
        if (!configured()) throw DomainException.unavailable("Cloud assets are disabled.");
        if (!files.claim(id, owner, kind)) {
            throw DomainException.badRequest("Choose an available, scanned attachment of the correct type.");
        }
    }

    @Override
    public void release(UUID id, UUID owner) {
        if (id != null) files.release(id, owner);
    }

    @Override
    public void requireClean(UUID id, UUID owner, Kind kind) {
        if (!configured()) throw DomainException.unavailable("Cloud assets are disabled.");
        if (id == null || files.byId(id).filter(asset -> asset.ownerId().equals(owner) && asset.kind() == kind).isEmpty()) {
            throw DomainException.conflict("A clean, private attachment is required.");
        }
    }

    @Transactional
    public boolean setProfilePhoto(Principal principal, UUID id, boolean hint) {
        var member = accounts.verified(principal);
        if (id.equals(member.photoAssetId())) return false;
        claim(id, member.id(), Kind.PHOTO);
        if (moderationEnabled) { photoModeration.enqueue(id, member.id(), hint); return true; }
        accounts.replacePhoto(member, id);
        release(member.photoAssetId(), member.id());
        return false;
    }

    public URI profilePhoto(Principal principal, UUID id) {
        if (!id.equals(accounts.current(principal).photoAssetId())) {
            throw DomainException.missing("Profile photo unavailable.");
        }
        return view(id);
    }

    @Override
    public URI download(UUID id) { return readLink(id, false); }

    @Override
    public URI view(UUID id) { return readLink(id, true); }

    private URI readLink(UUID id, boolean inline) {
        if (!configured()) throw DomainException.unavailable("Cloud downloads are disabled.");
        var asset = files.byId(id).orElseThrow(() -> DomainException.missing("The attachment is unavailable."));
        try {
            return inline ? storage.inlineLink(asset.storageKey()) : storage.downloadLink(asset.storageKey());
        } catch (IOException ex) {
            throw DomainException.unavailable("Cloud storage is temporarily unavailable.");
        }
    }

    @Scheduled(cron = "0 0 */6 * * *")
    void purgeExpired() {
        if (!configured()) return;
        for (var asset : files.expired()) {
            try {
                storage.delete(asset.storageKey());
                files.forget(asset.id());
            } catch (IOException ex) {
                LOG.warn("Private asset cleanup will retry for asset {}", asset.id());
            }
        }
    }
}
