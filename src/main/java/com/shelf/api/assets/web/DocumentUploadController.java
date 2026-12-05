package com.shelf.api.assets.web;

import com.shelf.api.assets.service.DocumentUploads;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents")
class DocumentUploadController {
    private final DocumentUploads uploads;

    DocumentUploadController(DocumentUploads uploads) { this.uploads = uploads; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    DocumentUploads.Session initiate(Principal principal, @Valid @RequestBody DocumentUploads.Manifest manifest) {
        return uploads.initiate(principal, manifest);
    }

    @PostMapping("/{id}/uploads/{number}/urls")
    DocumentUploads.UploadPlan urls(Principal principal, @PathVariable UUID id, @PathVariable int number) {
        return uploads.sign(principal, id, number);
    }

    record Receipts(@NotNull @Size(max = 32) List<@NotBlank @Size(max = 128) String> etags) {}

    @PostMapping("/{id}/uploads/{number}/complete")
    DocumentUploads.Session complete(Principal principal, @PathVariable UUID id, @PathVariable int number,
                                     @Valid @RequestBody Receipts receipts) {
        return uploads.complete(principal, id, number, receipts.etags());
    }
}
