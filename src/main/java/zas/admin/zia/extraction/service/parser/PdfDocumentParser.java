package zas.admin.zia.extraction.service.parser;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.PageDrawer;
import org.apache.pdfbox.rendering.PageDrawerParameters;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import zas.admin.zia.extraction.service.image.PixelBudget;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

/**
 * PDF uploads, rendered with PDFBox. Scanned pages compressed with JBIG2 or JPEG 2000 are decoded by the
 * jbig2-imageio and jai-imageio-jpeg2000 plugins (without them PDFBox draws those images blank).
 * <p>
 * The {@link PixelBudget} only bounds the rendered page (the canvas), not the embedded raster images PDFBox decodes
 * while drawing it: a highly compressed scan (e.g. JBIG2) can declare a huge resolution and decode into gigabytes
 * before being scaled down. {@link BoundedPdfRenderer} enables subsampling (PDFBox then decodes closer to the scale
 * it draws at) and rejects, from its declared size alone (nothing decoded yet), any embedded image above
 * {@code zia.extraction.image.max-pixels}.
 */
@Component
class PdfDocumentParser implements DocumentParser {

    private static final List<String> SUPPORTED_MIME_TYPES = List.of("application/pdf");

    static {
        ImageIoPlugins.removeJaiImageIoCorePlugins();
    }

    private final long maxImagePixels;

    PdfDocumentParser(@Value("${zia.extraction.image.max-pixels:50000000}") long maxImagePixels) {
        if (maxImagePixels < 1) {
            throw new IllegalArgumentException("zia.extraction.image.max-pixels must be >= 1");
        }
        this.maxImagePixels = maxImagePixels;
    }

    @Override
    public DocumentPages open(byte[] documentBytes) throws IOException {
        return new PdfPages(Loader.loadPDF(documentBytes), maxImagePixels);
    }

    @Override
    public List<String> supportedMimeTypes() {
        return SUPPORTED_MIME_TYPES;
    }

    /**
     * Scale (pixels per point) to render a page of this layout at, so that the image fits the budget. PDFBox sizes
     * the image {@code floor(points x scale)} in float arithmetic, which can exceed the fitted size by one pixel when
     * the scale is rounded to a float: the scale is lowered to the float just below until it does not.
     */
    static float renderScale(PageLayout layout, PixelBudget budget) {
        PixelBudget.Size size = budget.fitPage(layout.widthPt(), layout.heightPt());
        float scale = (float) size.scale();
        while (renderedSide(layout.widthPt(), scale) > size.width()
                || renderedSide(layout.heightPt(), scale) > size.height()) {
            scale = Math.nextDown(scale);
        }
        return scale;
    }

    /** Side of the image PDFBox renders (PDFRenderer.renderImage: floor of points x scale, at least 1). */
    static int renderedSide(float points, float scale) {
        return (int) Math.max(Math.floor(points * scale), 1);
    }

    /** A loaded PDF; pages rendered on demand, directly at the scale of the budget (no resize afterwards). */
    private static final class PdfPages implements DocumentPages {

        private final PDDocument document;
        private final PDFRenderer renderer;

        PdfPages(PDDocument document, long maxImagePixels) {
            this.document = document;
            this.renderer = new BoundedPdfRenderer(document, maxImagePixels);
        }

        @Override
        public int pageCount() {
            return document.getNumberOfPages();
        }

        @Override
        public synchronized PageLayout layout(int index) {
            PDPage page = document.getPage(index);
            PDRectangle cropBox = page.getCropBox();
            boolean quarterTurn = Math.floorMod(page.getRotation(), 180) == 90;
            return quarterTurn
                    ? new PageLayout(cropBox.getHeight(), cropBox.getWidth())
                    : new PageLayout(cropBox.getWidth(), cropBox.getHeight());
        }

        @Override
        public synchronized BufferedImage render(int index, PixelBudget budget) throws IOException {
            return renderer.renderImage(index, renderScale(layout(index), budget));
        }

        @Override
        public synchronized void close() throws IOException {
            document.close();
        }
    }

    /**
     * Renders with image subsampling enabled (PDFBox then decodes an embedded image close to the resolution it is
     * actually drawn at, instead of always at its full declared resolution) and a hard cap on the declared pixel
     * count of any embedded image, checked before PDFBox allocates its decoded raster.
     */
    private static final class BoundedPdfRenderer extends PDFRenderer {

        private final long maxImagePixels;

        BoundedPdfRenderer(PDDocument document, long maxImagePixels) {
            super(document);
            this.maxImagePixels = maxImagePixels;
            setSubsamplingAllowed(true);
        }

        @Override
        protected PageDrawer createPageDrawer(PageDrawerParameters parameters) throws IOException {
            return new BoundedPageDrawer(parameters, maxImagePixels);
        }
    }

    /**
     * Rejects an embedded image whose declared size (width x height, from its dictionary, nothing decoded yet)
     * exceeds the limit, and also tracks the running total for the page: several images each within the limit
     * could otherwise still add up to exhaust memory while the page is drawn.
     */
    private static final class BoundedPageDrawer extends PageDrawer {

        private final long maxImagePixels;
        private long decodedPixels;

        BoundedPageDrawer(PageDrawerParameters parameters, long maxImagePixels) throws IOException {
            super(parameters);
            this.maxImagePixels = maxImagePixels;
        }

        @Override
        public void drawImage(PDImage image) throws IOException {
            int width = image.getWidth();
            int height = image.getHeight();
            if (width <= 0 || height <= 0) {
                throw new IOException("Embedded image has an invalid declared size: %dx%d.".formatted(width, height));
            }
            long pixels = (long) width * height;
            if (pixels > maxImagePixels - decodedPixels) {
                throw new IOException(
                        "Embedded images of this page exceed %d megapixels in total (maximum %d megapixels)."
                                .formatted((decodedPixels + pixels) / 1_000_000, maxImagePixels / 1_000_000));
            }
            decodedPixels += pixels;
            super.drawImage(image);
        }
    }
}
