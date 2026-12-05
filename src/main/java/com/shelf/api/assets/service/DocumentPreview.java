package com.shelf.api.assets.service;

import com.shelf.api.common.error.DomainException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

final class DocumentPreview {
    static int generate(Path original, Path preview, Path cover) throws IOException {
        try (var source = Loader.loadPDF(original.toFile(), IOUtils.createTempFileOnlyStreamCache());
             var sample = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
            DocumentValidator.checkPdf(source);
            var renderer = new PDFRenderer(source);
            renderer.setSubsamplingAllowed(true);
            for (int index = 0; index < Math.min(source.getNumberOfPages(), 5); index++) {
                var box = source.getPage(index).getCropBox();
                float edge = Math.max(box.getWidth(), box.getHeight());
                if (!Float.isFinite(edge) || box.getWidth() <= 0 || box.getHeight() <= 0) {
                    throw DomainException.badRequest("Invalid PDF page dimensions.");
                }
                var image = renderer.renderImage(index, Math.min(2, 1200 / edge));
                try {
                    addPage(sample, image);
                    if (index == 0) writeCover(image, cover);
                } finally {
                    image.flush();
                }
            }
            sample.save(preview.toFile());
            return source.getNumberOfPages();
        }
    }

    static void addPage(PDDocument document, BufferedImage image) throws IOException {
        var rgb = image.getType() == BufferedImage.TYPE_INT_RGB ? image : resize(image, image.getWidth(), image.getHeight());
        try {
            var page = new PDPage(new PDRectangle(rgb.getWidth(), rgb.getHeight()));
            document.addPage(page);
            var jpeg = JPEGFactory.createFromImage(document, rgb, 0.80f);
            try (var content = new PDPageContentStream(document, page)) {
                content.drawImage(jpeg, 0, 0, rgb.getWidth(), rgb.getHeight());
            }
        } finally {
            if (rgb != image) rgb.flush();
        }
    }

    private static void writeCover(BufferedImage image, Path cover) throws IOException {
        double ratio = Math.min(1, 256.0 / Math.max(image.getWidth(), image.getHeight()));
        var small = resize(image, Math.max(1, (int) (image.getWidth() * ratio)),
                Math.max(1, (int) (image.getHeight() * ratio)));
        try {
            ImageIO.write(small, "jpeg", cover.toFile());
        } finally {
            small.flush();
        }
    }

    private static BufferedImage resize(BufferedImage image, int width, int height) {
        var result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private DocumentPreview() {}
}
