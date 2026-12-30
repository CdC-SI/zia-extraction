package zas.admin.zia.extraction.service.extraction;

import java.util.*;

/**
 * Merges the extractions of the pages of a document:
 * <ul>
 *     <li>a value found on several pages keeps the one with the highest confidence (the first page on a tie);</li>
 *     <li>the rows of a collection are concatenated in page order and all kept, even when a row has the same
 *     values as a row of another page: identical values do not prove the source row is duplicated (e.g. two
 *     distinct billed services can share the same code and amount), so dropping it would silently lose a billed
 *     item; a warning is added instead so a true duplicated page can still be noticed;</li>
 *     <li>the document type is the first one given.</li>
 * </ul>
 */
final class ExtractionResultMerger {

    private ExtractionResultMerger() {
    }

    /**
     * @param warnings warnings of the request and of the processing, put before the warnings of the pages
     */
    static ExtractionResponse merge(ExtractionRequest request, List<PageExtraction> pages, List<String> warnings) {
        Map<String, ExtractedField> fields = new LinkedHashMap<>();
        for (FieldDefinition field : request.fields()) {
            ExtractedField best = null;
            for (PageExtraction page : pages) {
                ExtractedField candidate = page.fields().get(field.key());
                if (candidate != null && (best == null || confidence(candidate) > confidence(best))) {
                    best = candidate;
                }
            }
            if (best != null) {
                fields.put(field.key(), best);
            }
        }

        Map<String, List<Map<String, ExtractedField>>> collections = new LinkedHashMap<>();
        Set<String> duplicateRowWarnings = new LinkedHashSet<>();
        for (CollectionDefinition collection : request.collections()) {
            collections.put(collection.key(), mergeRows(collection.key(), pages, duplicateRowWarnings));
        }

        String documentType = pages.stream()
                .map(PageExtraction::documentType)
                .filter(type -> type != null && !type.isBlank())
                .findFirst()
                .orElse(null);

        Set<String> allWarnings = new LinkedHashSet<>(warnings);
        allWarnings.addAll(duplicateRowWarnings);
        for (PageExtraction page : pages) {
            page.warnings().forEach(warning -> allWarnings.add("%s: %s".formatted(page.label(), warning)));
        }
        return new ExtractionResponse(request.profile(), documentType, fields,
                collections.isEmpty() ? null : collections, List.copyOf(allWarnings));
    }

    /**
     * Concatenates the rows of {@code collection} across {@code pages}, keeping all of them (even rows with the
     * same values as a row of another page): a warning is added for those instead, since identical values do not
     * prove the row is a duplicate of the other page rather than a distinct one that happens to share the same
     * values.
     */
    private static List<Map<String, ExtractedField>> mergeRows(String collection, List<PageExtraction> pages,
                                                                 Set<String> warnings) {
        List<Map<String, ExtractedField>> rows = new ArrayList<>();
        Map<Map<String, String>, Integer> pageByRowValues = new HashMap<>();
        for (PageExtraction page : pages) {
            for (Map<String, ExtractedField> row : page.collections().getOrDefault(collection, List.of())) {
                if (row.isEmpty()) {
                    continue;
                }
                rows.add(row);
                Map<String, String> values = new HashMap<>();
                row.forEach((name, field) -> values.put(name, field.value()));
                Integer firstPage = pageByRowValues.putIfAbsent(values, page.page());
                if (firstPage != null && !firstPage.equals(page.page())) {
                    warnings.add(("Collection '%s' has a row with the same values on pages %d and %d; both are "
                            + "kept in case they are distinct.").formatted(collection, firstPage, page.page()));
                }
            }
        }
        return rows;
    }

    private static double confidence(ExtractedField field) {
        return field.confidence() == null ? 0.0 : field.confidence();
    }
}
