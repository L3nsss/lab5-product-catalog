package ua.kpi.comsys.polyglot

import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import ua.kpi.comsys.polyglot.java.JavaProductRepository
import ua.kpi.comsys.polyglot.java.ProductBatchQuery
import ua.kpi.comsys.polyglot.kotlin.ProductCatalogOptimizer

@Timeout(10)
class KotlinServiceTest {
    @Test
    fun `suspend API accepts Java record and retains requested category`() = runBlocking {
        val repository = object : JavaProductRepository() {
            override fun findBasePrice(productId: Long): BigDecimal? = when (productId) {
                1L -> BigDecimal("12.35")
                else -> null
            }
        }
        ProductCatalogOptimizer(repository).use { service ->
            val query = ProductBatchQuery(listOf(1L, 99L), "BOOKS")

            val result = service.calculateBatchValue(query, BigDecimal("0.15"))

            assertEquals(2, result.processedCount())
            assertEquals(BigDecimal("12.50"), result.totalCatalogValue())
            assertEquals(listOf("BOOKS"), result.categories())
        }
    }

    @Test
    fun `suspend API rejects negative fallback even for empty input`() {
        ProductCatalogOptimizer(JavaProductRepository()).use { service ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    service.calculateBatchValue(ProductBatchQuery(emptyList(), "ALL"), BigDecimal("-1"))
                }
            }
        }
    }

    @Test
    fun `closing service interrupts work started through direct suspend API`() = runBlocking {
        val repository = BlockingRepository()
        val service = ProductCatalogOptimizer(repository)
        val caller = launch {
            service.calculateBatchValue(ProductBatchQuery(listOf(1L), "ALL"), BigDecimal.TEN)
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { repository.entered.await(3, TimeUnit.SECONDS) })

            service.close()

            assertTrue(withContext(Dispatchers.IO) { repository.interrupted.await(3, TimeUnit.SECONDS) })
            withTimeout(3_000) { caller.join() }
            assertTrue(caller.isCancelled)
            service.close()
        } finally {
            caller.cancelAndJoin()
            service.close()
        }
    }

    @Test
    fun `cancelling caller interrupts work started through direct suspend API`() = runBlocking {
        val repository = BlockingRepository()
        ProductCatalogOptimizer(repository).use { service ->
            val caller = launch {
                service.calculateBatchValue(ProductBatchQuery(listOf(1L), "ALL"), BigDecimal.TEN)
            }
            try {
                assertTrue(withContext(Dispatchers.IO) { repository.entered.await(3, TimeUnit.SECONDS) })

                withTimeout(3_000) { caller.cancelAndJoin() }

                assertTrue(withContext(Dispatchers.IO) { repository.interrupted.await(3, TimeUnit.SECONDS) })
                assertTrue(caller.isCancelled)
            } finally {
                caller.cancelAndJoin()
            }
        }
    }

    private class BlockingRepository : JavaProductRepository() {
        val entered = CountDownLatch(1)
        val interrupted = CountDownLatch(1)

        override fun findBasePrice(productId: Long): BigDecimal? {
            entered.countDown()
            return try {
                Thread.sleep(30_000)
                throw AssertionError("Direct suspend lookup should have been cancelled")
            } catch (exception: InterruptedException) {
                interrupted.countDown()
                Thread.currentThread().interrupt()
                null
            }
        }
    }
}
