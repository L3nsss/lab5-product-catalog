package ua.kpi.comsys.java;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import ua.kpi.comsys.polyglot.java.JavaProductRepository;
import ua.kpi.comsys.polyglot.java.PricingSummary;
import ua.kpi.comsys.polyglot.kotlin.ProductCatalogOptimizer;
import ua.kpi.comsys.polyglot.kotlin.RepositoryExtensionsKt;

/** Java entry point exercising records, extensions, overloads and static Kotlin ABI. */
public class HybridApp {
    public static void main(String[] args) {
        System.out.println("=== Java 25 - Kotlin Polyglot Interop Application ===");
        var repo = new JavaProductRepository();
        String badge = RepositoryExtensionsKt.storeHeader(repo);
        System.out.println("Extension Result: " + badge);
        List<Long> ids = List.of(1L, 2L, 3L, 999L);

        try (var service = new ProductCatalogOptimizer(repo)) {
            long start = System.nanoTime();
            // @JvmOverloads: omitted defaultPrice becomes BigDecimal.TEN.
            CompletableFuture<PricingSummary> future = service.calculateBatchValueAsync(ids);
            var result = future.join();
            System.out.println("Processed result: " + result);
            System.out.printf("Parallel duration: %d ms%n", (System.nanoTime() - start) / 1_000_000);
            System.out.println("Custom fallback: "
                    + service.calculateBatchValueAsync(ids, new BigDecimal("25.00")).join());
        }

        // @JvmStatic + @JvmOverloads: no Companion access and no defaultPrice argument.
        System.out.println("Static facade: "
                + ProductCatalogOptimizer.calculateBatchValueAsync(repo, List.of(999L)).join());
        try (var service = new ProductCatalogOptimizer(repo)) {
            try {
                service.calculateBatchValueAsync(ids, new BigDecimal("-1"));
            } catch (IllegalArgumentException exception) {
                System.out.println("Validation: " + exception.getMessage());
            }
        }
    }
}
