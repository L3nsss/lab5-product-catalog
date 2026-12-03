package ua.kpi.comsys.polyglot.java;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Exact decimal catalog total and the category supplied by the query. */
public record PricingSummary(int processedCount, BigDecimal totalCatalogValue,
                             List<String> categories) {
    public PricingSummary {
        if (processedCount < 0) {
            throw new IllegalArgumentException("Processed count must be nonnegative");
        }
        Objects.requireNonNull(totalCatalogValue, "Total catalog value required");
        Objects.requireNonNull(categories, "Categories required");
        if (totalCatalogValue.signum() < 0) {
            throw new IllegalArgumentException("Total catalog value must be nonnegative");
        }
        categories = List.copyOf(categories);
    }
}
