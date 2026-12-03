package ua.kpi.comsys.polyglot;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import ua.kpi.comsys.polyglot.java.JavaProductRepository;
import ua.kpi.comsys.polyglot.java.PricingSummary;
import ua.kpi.comsys.polyglot.kotlin.ProductCatalogOptimizer;
import ua.kpi.comsys.polyglot.kotlin.RepositoryExtensionsKt;

import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class JavaInteropTest {
    private static JavaProductRepository repository(Map<Long, BigDecimal> prices) {
        return new JavaProductRepository() {
            @Override
            public @Nullable BigDecimal findBasePrice(long productId) {
                return prices.get(productId);
            }
        };
    }

    @Test
    void actualJavaRepositoryReturnsKnownPriceAndNullForUnknownId() {
        var repository = new JavaProductRepository();

        assertEquals(new BigDecimal("1299.90"), repository.findBasePrice(1L));
        assertNull(repository.findBasePrice(999L));
        assertEquals("KPI-COMSYS-MAIN", repository.getStoreLocation());
        assertEquals("<< STORE: KPI-COMSYS-MAIN >>", RepositoryExtensionsKt.storeHeader(repository));
    }

    @Test
    void javaCanCallDefaultOverloadAndMissingPricesUseTen() {
        try (var service = new ProductCatalogOptimizer(repository(Map.of(1L, new BigDecimal("20.25"))))) {
            CompletableFuture<PricingSummary> future = service.calculateBatchValueAsync(List.of(1L, 99L));
            var result = future.join();

            assertEquals(2, result.processedCount());
            assertEquals(new BigDecimal("30.25"), result.totalCatalogValue());
            assertEquals(List.of("ALL"), result.categories());
        }
    }

    @Test
    void customFallbackPreservesDecimalPrecisionAndRepeatedIds() {
        var prices = Map.of(1L, new BigDecimal("0.10"), 2L, new BigDecimal("0.20"));
        try (var service = new ProductCatalogOptimizer(repository(prices))) {
            var result = service.calculateBatchValueAsync(List.of(1L, 2L, 1L, 99L), new BigDecimal("0.03")).join();

            assertEquals(4, result.processedCount());
            assertEquals(new BigDecimal("0.43"), result.totalCatalogValue());
        }
    }

    @Test
    void emptyBatchHasZeroCountAndValue() {
        try (var service = new ProductCatalogOptimizer(repository(Map.of()))) {
            var result = service.calculateBatchValueAsync(List.of()).join();

            assertEquals(0, result.processedCount());
            assertEquals(0, BigDecimal.ZERO.compareTo(result.totalCatalogValue()));
            assertEquals(List.of("ALL"), result.categories());
        }
    }

    @Test
    void zeroIsAnAllowedFallbackPrice() {
        try (var service = new ProductCatalogOptimizer(repository(Map.of()))) {
            var result = service.calculateBatchValueAsync(List.of(99L), BigDecimal.ZERO).join();

            assertEquals(1, result.processedCount());
            assertEquals(0, BigDecimal.ZERO.compareTo(result.totalCatalogValue()));
        }
    }

    @Test
    void javaCanCallStaticFacadeWithoutCompanionAndWithDefaultPrice() {
        var repository = repository(Map.of(1L, new BigDecimal("2.50")));

        var result = ProductCatalogOptimizer.calculateBatchValueAsync(repository, List.of(1L, 99L)).join();
        var custom = ProductCatalogOptimizer.calculateBatchValueAsync(repository, List.of(99L), new BigDecimal("7.25")).join();

        assertEquals(new BigDecimal("12.50"), result.totalCatalogValue());
        assertEquals(new BigDecimal("7.25"), custom.totalCatalogValue());
    }

    @Test
    void generatedAbiContainsStaticOverloadAndThrowsDeclaration() throws NoSuchMethodException {
        var facade = ProductCatalogOptimizer.class.getMethod("calculateBatchValueAsync", JavaProductRepository.class, List.class);
        var instance = ProductCatalogOptimizer.class.getMethod("calculateBatchValueAsync", List.class);

        assertTrue(Modifier.isStatic(facade.getModifiers()));
        assertEquals(CompletableFuture.class, facade.getReturnType());
        assertTrue(List.of(facade.getExceptionTypes()).contains(IllegalArgumentException.class));
        assertTrue(List.of(instance.getExceptionTypes()).contains(IllegalArgumentException.class));
    }

    @Test
    void pricesAreFetchedConcurrentlyOnVirtualThreads() throws Exception {
        int count = 4;
        var entered = new CountDownLatch(count);
        var release = new CountDownLatch(1);
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        var repository = new JavaProductRepository() {
            @Override
            public BigDecimal findBasePrice(long productId) {
                threads.add(Thread.currentThread());
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Price lookups did not run concurrently");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new CancellationException("Lookup interrupted");
                }
                return BigDecimal.ONE;
            }
        };

        try (var service = new ProductCatalogOptimizer(repository)) {
            var future = service.calculateBatchValueAsync(List.of(1L, 2L, 3L, 4L));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS), "All lookups must start before any is released");
                assertEquals(count, threads.size());
                assertTrue(threads.stream().allMatch(Thread::isVirtual));
            } finally {
                release.countDown();
            }
            assertEquals(new BigDecimal("4"), future.get(3, TimeUnit.SECONDS).totalCatalogValue());
        } finally {
            release.countDown();
        }
    }

    @Test
    void repositoryFailureIsDeliveredThroughCompletableFuture() {
        var repository = new JavaProductRepository() {
            @Override
            public BigDecimal findBasePrice(long productId) {
                throw new IllegalStateException("database unavailable");
            }
        };
        try (var service = new ProductCatalogOptimizer(repository)) {
            var failure = assertThrows(CompletionException.class,
                    () -> service.calculateBatchValueAsync(List.of(1L)).join());

            assertInstanceOf(IllegalStateException.class, failure.getCause());
            assertEquals("database unavailable", failure.getCause().getMessage());
        }
    }

    @Test
    void oneFailedBatchDoesNotPreventLaterIndependentBatch() {
        var repository = new JavaProductRepository() {
            @Override
            public BigDecimal findBasePrice(long productId) {
                if (productId == 99L) {
                    throw new IllegalStateException("unavailable product");
                }
                return BigDecimal.ONE;
            }
        };
        try (var service = new ProductCatalogOptimizer(repository)) {
            assertThrows(CompletionException.class, () -> service.calculateBatchValueAsync(List.of(99L)).join());
            assertEquals(BigDecimal.ONE, service.calculateBatchValueAsync(List.of(1L)).join().totalCatalogValue());
        }
    }

    @Test
    void negativeFallbackIsRejectedBeforeAnyLookup() {
        var repository = new JavaProductRepository() {
            @Override
            public BigDecimal findBasePrice(long productId) {
                fail("An invalid request must not start repository work");
                return BigDecimal.ZERO;
            }
        };
        try (var service = new ProductCatalogOptimizer(repository)) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.calculateBatchValueAsync(List.of(1L), new BigDecimal("-0.01")));
        }
    }

    @Test
    void futureCancellationInterruptsBlockingLookup() throws Exception {
        var blocking = new BlockingRepository();
        try (var service = new ProductCatalogOptimizer(blocking)) {
            var future = service.calculateBatchValueAsync(List.of(1L));
            assertTrue(blocking.entered.await(3, TimeUnit.SECONDS));

            assertTrue(future.cancel(true));

            assertTrue(blocking.interrupted.await(3, TimeUnit.SECONDS), "Cancellation must interrupt blocking I/O");
            assertTrue(future.isCancelled());
        }
    }

    @Test
    void closeCancelsWorkAndRejectsNewRequests() throws Exception {
        var blocking = new BlockingRepository();
        var service = new ProductCatalogOptimizer(blocking);
        try {
            var future = service.calculateBatchValueAsync(List.of(1L));
            assertTrue(blocking.entered.await(3, TimeUnit.SECONDS));

            service.close();

            assertTrue(blocking.interrupted.await(3, TimeUnit.SECONDS));
            assertThrows(CancellationException.class, future::join);
            assertThrows(IllegalStateException.class, () -> service.calculateBatchValueAsync(List.of(1L)));
            assertDoesNotThrow(service::close);
        } finally {
            service.close();
        }
    }

    private static final class BlockingRepository extends JavaProductRepository {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch interrupted = new CountDownLatch(1);

        @Override
        public @Nullable BigDecimal findBasePrice(long productId) {
            entered.countDown();
            try {
                Thread.sleep(30_000);
                throw new AssertionError("Lookup should have been cancelled");
            } catch (InterruptedException exception) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }
}
