package com.shelf.api.assets.service;

import com.shelf.api.assets.api.Assets;
import com.shelf.api.assets.domain.UploadDocument.Type;
import com.shelf.api.assets.integration.AssetProperties;
import com.shelf.api.common.error.DomainException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

@Component
class DocumentValidator {
    Validated prepare(Path source, Path photoOutput, Assets.Kind kind) throws IOException {
        if (kind == Assets.Kind.PHOTO) {
            return new Validated(photoOutput, normalizePhoto(source, photoOutput));
        }

        try (var pdf = Loader.loadPDF(source.toFile(), IOUtils.createTempFileOnlyStreamCache())) {
            checkPdf(pdf);
        }
        return new Validated(source, "application/pdf");
    }

    static void checkUpload(Type type, String mime, long bytes) {
        boolean pdf = type == Type.PDF;
        if (!(pdf ? "application/pdf".equals(mime) : Set.of("image/jpeg", "image/png", "image/webp").contains(mime))) {
            throw DomainException.badRequest("Choose a PDF or provide ordered JPEG, PNG or WebP scan pages.");
        }
        if (bytes <= 0 || bytes > (pdf ? AssetProperties.DOCUMENT_BYTES : AssetProperties.IMAGE_BYTES)) {
            throw DomainException.badRequest("PDFs must fit within 256 MiB and individual scan pages within 16 MiB.");
        }
    }

    static void checkPdf(PDDocument pdf) {
        if (pdf.isEncrypted() || pdf.getNumberOfPages() < 1 || pdf.getNumberOfPages() > AssetProperties.MAX_PAGES) {
            throw DomainException.badRequest("Use an unencrypted PDF with 1–200 pages.");
        }
        var catalog = pdf.getDocumentCatalog().getCOSObject();
        var names = catalog.getCOSDictionary(COSName.NAMES);
        if (catalog.containsKey(COSName.OPEN_ACTION) || catalog.containsKey(COSName.AA)
                || names != null && (names.containsKey(COSName.JAVA_SCRIPT) || names.containsKey(COSName.EMBEDDED_FILES))) {
            throw DomainException.badRequest("Export the document as a plain PDF without actions or attachments.");
        }
    }

    static BufferedImage scanPage(Path source, String declaredType) throws IOException {
        try (var input = ImageIO.createImageInputStream(source.toFile())) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw DomainException.badRequest("Unreadable scan page.");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (!declaredType.equals("image/" + reader.getFormatName().toLowerCase(Locale.ROOT))
                        || (long) width * height > 50_000_000) {
                    throw DomainException.badRequest("Check the image type and use a scan under 50 megapixels.");
                }
                int sample = Math.max(1, Math.ceilDiv(Math.max(width, height), 2400));
                var params = reader.getDefaultReadParam();
                params.setSourceSubsampling(sample, sample, 0, 0);
                return reader.read(0, params);
            } finally {
                reader.dispose();
            }
        }
    }

    private String normalizePhoto(Path source, Path destination) throws IOException {
        try (var input = ImageIO.createImageInputStream(source.toFile())) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw DomainException.badRequest("Use a valid JPEG or PNG photo.");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                var format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Set.of("jpeg", "png").contains(format) || (long) reader.getWidth(0) * reader.getHeight(0) > 25_000_000) {
                    throw DomainException.badRequest("Use a JPEG or PNG photo under 25 megapixels.");
                }
                var image = reader.read(0);
                try {
                    if (!ImageIO.write(image, format, destination.toFile())) {
                        throw DomainException.badRequest("This photo could not be prepared.");
                    }
                } finally {
                    image.flush();
                }
                return "image/" + format;
            } finally {
                reader.dispose();
            }
        }
    }

    record Validated(Path file, String mediaType) {}
}
