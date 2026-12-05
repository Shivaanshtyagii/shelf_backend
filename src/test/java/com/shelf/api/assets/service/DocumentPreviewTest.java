package com.shelf.api.assets.service;

import com.shelf.api.common.error.DomainException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;

class DocumentPreviewTest {
    @TempDir Path dir;

    @ParameterizedTest
    @ValueSource(ints = {1, 4, 5, 6, 100, 200, 201})
    void preservesOriginalAndCapsPreviewAtFivePages(int count) throws Exception {
        var original = dir.resolve("source.pdf");
        try (var doc = new PDDocument()) {
            for (int i = 0; i < count; i++) doc.addPage(new PDPage());
            doc.save(original.toFile());
        }
        var before = Files.readAllBytes(original);
        var preview = dir.resolve("preview.pdf");
        var cover = dir.resolve("thumbnail.jpg");
        if (count > 200) {
            assertThatThrownBy(() -> DocumentPreview.generate(original, preview, cover)).isInstanceOf(DomainException.class);
            assertThat(preview).doesNotExist();
            return;
        }
        assertThat(DocumentPreview.generate(original, preview, cover)).isEqualTo(count);
        assertThat(Files.readAllBytes(original)).isEqualTo(before);
        try (var doc = Loader.loadPDF(preview.toFile())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(Math.min(count, 5));
        }
        var thumbnail = ImageIO.read(cover.toFile());
        assertThat(Math.max(thumbnail.getWidth(), thumbnail.getHeight())).isEqualTo(256);
    }
}
