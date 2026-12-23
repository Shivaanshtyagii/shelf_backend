package com.shelf.api.assets.web;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.assets.api.UploadedAssetResponse;
import com.shelf.api.assets.service.AssetService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;

@RestController
class AssetController {
    private final AssetService assets;
    private final tools.jackson.databind.json.JsonMapper json;
    private final jakarta.validation.Validator validator;

    AssetController(AssetService assets, tools.jackson.databind.json.JsonMapper json, jakarta.validation.Validator validator) {
        this.assets = assets;
        this.json=json; this.validator=validator;
    }

    @PutMapping("/api/account/profile/photo")
    ResponseEntity<?> setProfilePhoto(Principal principal, @Valid @RequestBody ProfilePhotoRequest request) {
        return assets.setProfilePhoto(principal, request.assetId(), Boolean.TRUE.equals(request.clientFlagHint()))
                ? ResponseEntity.accepted().body(java.util.Map.of("status","PENDING_REVIEW")) : ResponseEntity.noContent().build();
    }

    @GetMapping("/api/account/profile/photo/{id}")
    ResponseEntity<Void> profilePhoto(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore())
                .location(assets.profilePhoto(principal, id)).build();
    }

    record ProfilePhotoRequest(@NotNull UUID assetId, Boolean clientFlagHint) {}

    @PostMapping(value = "/api/assets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    UploadedAssetResponse upload(Principal principal, @RequestParam Assets.Kind kind,
                                 @RequestPart MultipartFile file, @RequestParam(required=false) String clientModerationSignals) throws IOException {
        String signals=null;
        if(clientModerationSignals!=null) {
            if(clientModerationSignals.length()>1024) throw com.shelf.api.common.error.DomainException.badRequest("Invalid moderation metadata.");
            try {
                var signal=json.readValue(clientModerationSignals,com.shelf.api.common.moderation.ClientModerationSignal.class);
                if(signal==null || !validator.validate(signal).isEmpty()) throw new IllegalArgumentException();
                signals=json.writeValueAsString(signal);
            } catch(RuntimeException ex) { throw com.shelf.api.common.error.DomainException.badRequest("Invalid moderation metadata."); }
        }
        try (var input = file.getInputStream()) {
            var uploaded=assets.upload(principal, kind, input, file.getSize());
            if(signals!=null) assets.recordClientSignals(uploaded.id(),signals);
            return uploaded;
        }
    }
}
