package zas.admin.zia.extraction.service.ocr;

/**
 * Text of a page read by the vision model, in Markdown.
 *
 * @param page number of the page in the document (1-based)
 */
public record OcrPage(int page, String markdown) {
}
