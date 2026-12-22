package com.faire.catalogs.inventory.products

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.persistence.redis.AsyncRedisClient
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.SyncWrapperRedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class LocalInventoryServiceClientIdempotenceWriteFailureTest {
    @MiskTestModule
    private val module = Modules.override(OptionInventoryComponentTestModule).with(
        object : KAbstractModule() {
            override fun configure() {}

            @Provides
            @Singleton
            fun provideRedisClient(
                asyncRedisClient: AsyncRedisClient,
                syncWrapperRedisClientFactory: SyncWrapperRedisClient.Factory,
            ): RedisClient {
                return FailingIdempotenceWriteRedisClient(syncWrapperRedisClientFactory.create(asyncRedisClient))
            }
        },
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var redisClient: RedisClient

    private val failingRedisClient get() = redisClient as FailingIdempotenceWriteRedisClient

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        failingRedisClient.failNextIdempotenceWrite = false

        val brand = brandBuilderProvider.get().setName("Morgan Library Shop Supplier").build()
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        brandToken = brand.token
        productToken = product.token!!.toToken()
        productOptionToken = product.options.first().token!!.toToken()

        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_${productToken.id}",
            productToken = productToken,
            quantities = listOf(
                OptionQuantity(
                    productOptionToken = productOptionToken,
                    onHandQuantity = InventoryQuantity.Quantity(7),
                    committedQuantity = InventoryQuantity.Quantity(7),
                ),
            ),
        )
    }

    @Test
    fun `retrying adjustInventoryUnits after the idempotence key write fails applies the adjustment once`() {
        failingRedisClient.failNextIdempotenceWrite = true

        repeat(2) { adjust("d9vkmxmh7t_${productToken.id}", onHand = -6, committed = -6) }

        assertInventoryUnitsRemaining(onHand = 1L, committed = 1L)
    }

    @Test
    fun `retrying a positive committed adjustment after the idempotence key write fails applies it once`() {
        failingRedisClient.failNextIdempotenceWrite = true

        repeat(2) { adjust("5a9v8vhkbf_${productToken.id}", onHand = null, committed = 3) }

        assertInventoryUnitsRemaining(onHand = 7L, committed = 10L)
    }

    @Test
    fun `rolling back a rejected adjustment does not consume its idempotence token`() {
        val idempotenceToken = "rollback_retry_${productToken.id}"

        assertThatThrownBy {
            adjust(idempotenceToken, onHand = -8, committed = -8)
        }.isIllegalArgumentException(
            "committedUnits cannot be negative on $productOptionToken at ${brandInventoryLocationToken()}",
        )
        assertInventoryUnitsRemaining(onHand = 7L, committed = 7L)

        adjust("add_committed_${productToken.id}", onHand = null, committed = 3)
        repeat(2) { adjust(idempotenceToken, onHand = -8, committed = -8) }

        assertInventoryUnitsRemaining(onHand = -1L, committed = 2L)
    }

    @Test
    fun `concurrent calls with the same idempotence token apply the adjustment once`() {
        val workerCount = 4
        val ready = CountDownLatch(workerCount)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(workerCount)

        try {
            val futures = (1..workerCount).map {
                executor.submit {
                    ready.countDown()
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue()
                    adjust("concurrent_${productToken.id}", onHand = null, committed = 3)
                }
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue()
            start.countDown()
            for (future in futures) {
                future.get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }

        assertInventoryUnitsRemaining(onHand = 7L, committed = 10L)
    }

    private fun adjust(idempotenceToken: String, onHand: Long?, committed: Long) {
        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = onHand?.let { Adjustment(it) },
                    committedAdjustment = Adjustment(committed),
                ),
            ),
        )
    }

    private fun brandInventoryLocationToken(): Token<INVENTORY_LOCATION>? = transactor.callPrimaryReadOnly { session ->
        InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )?.token
    }

    private fun assertInventoryUnitsRemaining(onHand: Long, committed: Long) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        assertThat(quantities.committed).isQuantity(committed)
        assertThat(quantities.onHand).isQuantity(onHand)
    }
}

private class FailingIdempotenceWriteRedisClient(
    private val delegate: RedisClient,
) : RedisClient by delegate {
    var failNextIdempotenceWrite = false

    override fun setWithExpiry(key: RedisKey, data: ByteArray, expireMillis: Long): Boolean {
        if (failNextIdempotenceWrite && key.cacheName.contains("AdjustInventory.idempotenceCache")) {
            failNextIdempotenceWrite = false
            throw IllegalStateException("Redis command timeout on SET")
        }
        return delegate.setWithExpiry(key, data, expireMillis)
    }
}
