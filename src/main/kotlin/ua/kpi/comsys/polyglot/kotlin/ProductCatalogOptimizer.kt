package ua.kpi.comsys.polyglot.kotlin

import java.math.BigDecimal
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.future.future
import kotlinx.coroutines.runInterruptible
import ua.kpi.comsys.polyglot.java.JavaProductRepository
import ua.kpi.comsys.polyglot.java.PricingSummary
import ua.kpi.comsys.polyglot.java.ProductBatchQuery

/** Reusable Java/Kotlin service. The caller owns it and must close it. */
class ProductCatalogOptimizer(private val repository: JavaProductRepository) : AutoCloseable {
    private val loomDispatcher = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + loomDispatcher)
    private val lifecycleLock = Any()
    private var closed = false

    suspend fun calculateBatchValue(
        query: ProductBatchQuery,
        defaultPrice: BigDecimal
    ): PricingSummary = coroutineScope {
        require(defaultPrice.signum() >= 0) { "Default price must be nonnegative" }
        // Register before close can shut down the dispatcher. The task belongs to the
        // service, while awaiting it also propagates the caller's cancellation below.
        val batch = synchronized(lifecycleLock) {
            check(!closed) { "Optimizer is closed" }
            scope.async { processBatch(query, defaultPrice) }
        }
        try {
            batch.await()
        } finally {
            batch.cancel()
        }
    }

    private suspend fun processBatch(
        query: ProductBatchQuery,
        defaultPrice: BigDecimal
    ): PricingSummary = coroutineScope {
        val prices: List<BigDecimal> = query.productIds().map { id ->
            async(loomDispatcher) {
                // The Java @Nullable result must be resolved before entering a non-null list.
                runInterruptible { repository.findBasePrice(id) } ?: defaultPrice
            }
        }.awaitAll()
        val sum = prices.fold(BigDecimal.ZERO, BigDecimal::add)
        PricingSummary(prices.size, sum, listOf(query.categoryFilter()))
    }

    @JvmOverloads
    @Throws(IllegalArgumentException::class)
    fun calculateBatchValueAsync(
        productIds: List<Long>,
        defaultPrice: BigDecimal = BigDecimal.TEN
    ): CompletableFuture<PricingSummary> {
        require(defaultPrice.signum() >= 0) { "Default price must be nonnegative" }
        val query = ProductBatchQuery(productIds, "ALL")
        return synchronized(lifecycleLock) {
            check(!closed) { "Optimizer is closed" }
            scope.future { calculateBatchValue(query, defaultPrice) }
        }
    }

    override fun close() {
        synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            scope.cancel("Optimizer closed")
            loomDispatcher.close()
        }
    }

    companion object {
        /** One-shot static facade; its service is closed after completion or cancellation. */
        @JvmStatic
        @JvmOverloads
        @Throws(IllegalArgumentException::class)
        fun calculateBatchValueAsync(
            repository: JavaProductRepository,
            productIds: List<Long>,
            defaultPrice: BigDecimal = BigDecimal.TEN
        ): CompletableFuture<PricingSummary> {
            val service = ProductCatalogOptimizer(repository)
            try {
                val future = service.calculateBatchValueAsync(productIds, defaultPrice)
                future.whenComplete { _, _ -> service.close() }
                return future
            } catch (exception: Throwable) {
                service.close()
                throw exception
            }
        }
    }
}
