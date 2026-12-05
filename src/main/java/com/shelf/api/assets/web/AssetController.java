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

    AssetController(AssetService assets) {
        this.assets = assets;
    }

    @PutMapping("/api/account/profile/photo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setProfilePhoto(Principal principal, @Valid @RequestBody ProfilePhotoRequest request) {
        assets.setProfilePhoto(principal, request.assetId());
    }

    @GetMapping("/api/account/profile/photo/{id}")
    ResponseEntity<Void> profilePhoto(Principal principal, @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore())
                .location(assets.profilePhoto(principal, id)).build();
    }

    record ProfilePhotoRequest(@NotNull UUID assetId) {}

    @PostMapping(value = "/api/assets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    UploadedAssetResponse upload(Principal principal, @RequestParam Assets.Kind kind,
                                 @RequestPart MultipartFile file) throws IOException {
        try (var input = file.getInputStream()) {
            return assets.upload(principal, kind, input, file.getSize());
        }
    }
}
