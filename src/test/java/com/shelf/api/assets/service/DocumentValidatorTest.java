package com.shelf.api.assets.service;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.common.error.DomainException;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;

class DocumentValidatorTest {
    @ParameterizedTest
    @ValueSource(ints = {0,1,2,3,12,13,27,200,201})
    void pdfPageLimits(int pages) throws Exception {
        try (var doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) doc.addPage(new PDPage());
            if (pages == 0 || pages > 200) {
                assertThatThrownBy(() -> DocumentValidator.checkPdf(doc)).isInstanceOf(DomainException.class);
            } else {
                DocumentValidator.checkPdf(doc);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"OpenAction", "AA", "JavaScript", "EmbeddedFiles"})
    void rejectsActiveContentAndEmbeddedAttachments(String entry) throws Exception {
        try (var doc = new PDDocument()) {
            doc.addPage(new PDPage());
            var catalog = doc.getDocumentCatalog().getCOSObject();
            var names = new COSDictionary();
            catalog.setItem(COSName.NAMES, names);
            var parent = entry.equals("OpenAction") || entry.equals("AA") ? catalog : names;
            parent.setItem(COSName.getPDFName(entry), new COSDictionary());
            assertThatThrownBy(() -> DocumentValidator.checkPdf(doc)).isInstanceOf(DomainException.class)
                .hasMessageContaining("plain PDF");
        }
    }

    @Test void rejectsEncryptedPdfEvenWhenReadableWithoutPassword(@TempDir Path directory) throws Exception {
        var file = directory.resolve("encrypted.pdf");
        try (var doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.protect(new StandardProtectionPolicy("owner", "", new AccessPermission()));
            doc.save(file.toFile());
        }
        assertThatThrownBy(() -> new DocumentValidator().prepare(file, null, Assets.Kind.PDF))
            .isInstanceOf(DomainException.class).hasMessageContaining("unencrypted");
    }
}
