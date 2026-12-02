package br.com.curbanisoftware.docmanager;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.List;

final class DocumentPreview {
    record Page(byte[] png, int total) {}

    static byte[] createPdf(DocumentBatch.Template model, ExcelRows.Entry entry) throws IOException {
        var converter = PdfExporter.executable();
        var work = Files.createTempDirectory("doc-manager-previa-");
        try {
            var document = work.resolve("previa" + model.extension());
            DocumentBatch.fillDocument(model, entry, document);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Prévia interrompida.");
            }
            PdfExporter.convert(converter, work, List.of(document));
            return Files.readAllBytes(PdfExporter.result(document));
        } finally {
            DocumentBatch.removeWorkDirectory(work);
        }
    }

    static Page render(byte[] pdf, int index) throws IOException {
        try (var document = Loader.loadPDF(pdf)) {
            int total = document.getNumberOfPages();
            if (index < 0 || index >= total) {
                throw new IOException("Página indisponível na prévia.");
            }
            var crop = document.getPage(index).getCropBox();
            float scale = Math.min(1.6f, 1500f / Math.max(crop.getWidth(), crop.getHeight()));
            var renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            var image = renderer.renderImage(index, scale);
            var png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            return new Page(png.toByteArray(), total);
        }
    }
}
