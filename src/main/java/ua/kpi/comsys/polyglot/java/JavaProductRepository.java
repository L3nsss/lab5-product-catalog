package ua.kpi.comsys.polyglot.java;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;

/** A read-only, thread-safe in-memory catalog imitating blocking database I/O. */
public class JavaProductRepository {
    private final Map<Long, BigDecimal> prices = Map.of(
            1L, new BigDecimal("1299.90"),
            2L, new BigDecimal("2499.00"),
            3L, new BigDecimal("799.50"),
            4L, new BigDecimal("159.99"),
            5L, new BigDecimal("349.00")
    );

    /** Returns null when no product is registered; cancellation interrupts I/O. */
    public @Nullable BigDecimal findBasePrice(long productId) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextInt(150, 251));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            var cancelled = new CancellationException("Product lookup interrupted");
            cancelled.initCause(exception);
            throw cancelled;
        }
        return prices.get(productId);
    }

    public String getStoreLocation() {
        return "KPI-COMSYS-MAIN";
    }
}
