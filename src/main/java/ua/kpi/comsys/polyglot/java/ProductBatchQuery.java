package ua.kpi.comsys.polyglot.java;

import java.util.List;
import java.util.Objects;

/** Immutable snapshot of a catalog query. Duplicate identifiers are preserved. */
public record ProductBatchQuery(List<Long> productIds, String categoryFilter) {
    public ProductBatchQuery {
        Objects.requireNonNull(productIds, "Product IDs list required");
        Objects.requireNonNull(categoryFilter, "Category filter required");
        productIds = List.copyOf(productIds);
    }
}
