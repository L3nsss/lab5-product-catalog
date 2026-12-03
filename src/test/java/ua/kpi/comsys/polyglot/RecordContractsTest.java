package ua.kpi.comsys.polyglot;

import org.junit.jupiter.api.Test;
import ua.kpi.comsys.polyglot.java.PricingSummary;
import ua.kpi.comsys.polyglot.java.ProductBatchQuery;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordContractsTest {
    @Test
    void queryRetainsItsOriginalIdsWhenCallerChangesInput() {
        var ids = new ArrayList<>(List.of(1L, 2L));
        var query = new ProductBatchQuery(ids, "ELECTRONICS");

        ids.clear();

        assertEquals(List.of(1L, 2L), query.productIds());
        assertEquals("ELECTRONICS", query.categoryFilter());
        assertThrows(UnsupportedOperationException.class, () -> query.productIds().add(3L));
    }

    @Test
    void queryRejectsMissingListCategoryAndNullIds() {
        assertThrows(NullPointerException.class, () -> new ProductBatchQuery(null, "ALL"));
        assertThrows(NullPointerException.class, () -> new ProductBatchQuery(List.of(), null));
        assertThrows(NullPointerException.class,
                () -> new ProductBatchQuery(Arrays.asList(1L, null), "ALL"));
    }

    @Test
    void summaryRetainsItsOriginalCategoriesWhenCallerChangesInput() {
        var categories = new ArrayList<>(List.of("BOOKS"));
        var summary = new PricingSummary(2, new BigDecimal("15.50"), categories);

        categories.clear();

        assertEquals(List.of("BOOKS"), summary.categories());
        assertEquals(2, summary.processedCount());
        assertEquals(new BigDecimal("15.50"), summary.totalCatalogValue());
        assertThrows(UnsupportedOperationException.class, () -> summary.categories().clear());
    }

    @Test
    void summaryRejectsInvalidCountValueAndCategories() {
        assertThrows(IllegalArgumentException.class,
                () -> new PricingSummary(-1, BigDecimal.ZERO, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new PricingSummary(1, new BigDecimal("-0.01"), List.of()));
        assertThrows(NullPointerException.class, () -> new PricingSummary(0, null, List.of()));
        assertThrows(NullPointerException.class, () -> new PricingSummary(0, BigDecimal.ZERO, null));
        assertThrows(NullPointerException.class,
                () -> new PricingSummary(0, BigDecimal.ZERO, Arrays.asList((String) null)));
    }
}
