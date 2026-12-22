package com.faire.catalogs.inventory

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.redis.FakeRedisClient
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.OrderingProductInventoryCache
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.inventoryKey
import com.faire.products.inventory.mapToInventoryKeys
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsProductOptionAvailableInventoryFetcherTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithInventoryProductTestScenario.Factory

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var orderingProductInventoryCache: OrderingProductInventoryCache

    private lateinit var product: Product
    private lateinit var availableProductOption: ProductOption
    private lateinit var unavailableProductOption: ProductOption
    private lateinit var oversoldProductOption: ProductOption

    private lateinit var optionTokens: Set<Token<PRODUCT_OPTION>>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        availableProductOption = testScenario.availableProductOption
        unavailableProductOption = testScenario.unavailableProductOption
        oversoldProductOption = testScenario.oversoldProductOption

        optionTokens = testScenario.optionTokens
    }

    @Test
    @RunJobs
    fun `adjustReservedUnits updates the ProductOption availableUnits using deltas`() {
        val adjustments = mapOf(
            availableProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(8L),
            unavailableProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(10L),
            oversoldProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(-1L),
        )

        val expectedAvailableUnits = mapOf(
            availableProductOption.inventoryKey to Quantity(2L),
            unavailableProductOption.inventoryKey to Untracked,
            oversoldProductOption.inventoryKey to Quantity(-9L),
        )

        assertThat(eventBus.takeEvents<AvailableInventoryChangeEvent>()).isEmpty()

        inventoryServiceClient.adjustOnHandUnits(
            idempotenceToken = "adjust-reserved-units-test",
            productToken = product.token!!.toToken(),
            adjustments = adjustments.mapValues { (_, adj) -> -adj },
        )
        assertThat(productOptionAvailableInventoryFetcher.getAvailableUnits(expectedAvailableUnits.keys))
            .isEqualTo(expectedAvailableUnits)

        val events = eventBus.takeEvents<AvailableInventoryChangeEvent>()
        assertThat(events).hasSize(2)

        with(
            events.single { e ->
                e.brandToken == availableProductOption.brandToken!!.toToken<BRAND>() &&
                    e.productToken == availableProductOption.productToken!!.toToken<BRAND>() &&
                    e.productOptionToken == availableProductOption.token!!.toToken<BRAND>()
            },
        ) {
            assertThat(availableQuantity).isEqualTo(Quantity(2L))
        }

        with(
            events.single { e ->
                e.brandToken == oversoldProductOption.brandToken!!.toToken<BRAND>() &&
                    e.productToken == oversoldProductOption.productToken!!.toToken<BRAND>() &&
                    e.productOptionToken == oversoldProductOption.token!!.toToken<BRAND>()
            },
        ) {
            assertThat(availableQuantity).isEqualTo(Quantity(-9L))
        }

        val expectedReservedUnits = mapOf(
            availableProductOption.inventoryKey to Quantity.Zero,
            unavailableProductOption.inventoryKey to Quantity.Zero,
            oversoldProductOption.inventoryKey to Quantity.Zero,
        )
        transactor.callPrimaryReadOnly { session ->
            val adjustedTokens = adjustments.keys
            val dbInventoryUnits = ProductOptionAvailableInventoryUnitQueries.findByTokens(session, adjustedTokens)
            assertThat(dbInventoryUnits).allSatisfy { dbInventoryUnit ->
                val expectedAvailable = expectedAvailableUnits.getValue(dbInventoryUnit.inventoryKey)
                assertThat(dbInventoryUnit.availableUnits).isEqualTo(expectedAvailable)
                val expectedReserved = expectedReservedUnits.getValue(dbInventoryUnit.inventoryKey)
                assertThat(dbInventoryUnit.replicatedCommittedUnits).isEqualTo(expectedReserved)
                val expectedOnHand = expectedAvailableUnits.getValue(dbInventoryUnit.inventoryKey)
                assertThat(dbInventoryUnit.replicatedOnHandUnits).isEqualTo(expectedOnHand)
            }
        }

        assertThat(productOptionAvailableInventoryFetcher.getAvailableUnits(product.options.asInventoryKeys()))
            .isEqualTo(expectedAvailableUnits)
    }

    @Test
    fun `adjust available units updates redis iff the previous value is present`() {
        val adjustAmounts = mapOf(
            availableProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(20L),
            unavailableProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(-10L),
            oversoldProductOption.inventoryKey.optionToken to InventoryAdjustment.Adjustment(-40L),
        )
        var adjustedQuantitiesByKey = mapOf(
            availableProductOption.inventoryKey to Quantity(-10), // 10 - 20
            unavailableProductOption.inventoryKey to Untracked, // untracked + 10 is still untracked
            oversoldProductOption.inventoryKey to Quantity(30L), // -10 + 40
        )

        redisClient.reset()
        // initially, changing the values won't update redis because the values are not in redis.
        inventoryServiceClient.adjustOnHandUnits(
            idempotenceToken = "adjust-avail-redis-1",
            productToken = product.token!!.toToken(),
            adjustments = adjustAmounts.mapValues { (_, adj) -> -adj },
        )
        assertThat(cachedAvailableUnits()).isEmpty()

        // Reading the inventory populates redis.
        assertThat(
            productOptionAvailableInventoryFetcher.getAvailableUnits(product.options.asInventoryKeys()),
        ).isEqualTo(adjustedQuantitiesByKey)
        assertThat(cachedAvailableUnits()).isEqualTo(adjustedQuantitiesByKey.byOptionToken())

        // This time, because the values are in redis, they'll be updated.
        adjustedQuantitiesByKey = mapOf(
            availableProductOption.inventoryKey to Quantity(-30), // -10 - 20
            unavailableProductOption.inventoryKey to Untracked, // untracked + 10 is still untracked
            oversoldProductOption.inventoryKey to Quantity(70L), // 30 + 40
        )
        inventoryServiceClient.adjustOnHandUnits(
            idempotenceToken = "adjust-avail-redis-2",
            productToken = product.token!!.toToken(),
            adjustments = adjustAmounts.mapValues { (_, adj) -> -adj },
        )
        assertThat(cachedAvailableUnits()).isEqualTo(adjustedQuantitiesByKey.byOptionToken())
        assertThat(productOptionAvailableInventoryFetcher.getAvailableUnits(adjustedQuantitiesByKey.keys))
            .isEqualTo(adjustedQuantitiesByKey)
    }

    private fun cachedAvailableUnits(): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return orderingProductInventoryCache.readCacheValues(optionTokens)
            .mapValues { (_, info) -> info.availableQuantity }
    }

    private fun Map<OptionInventoryKey, InventoryQuantity>.byOptionToken():
        Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return mapKeys { (key, _) -> key.optionToken }
    }
}

internal fun Iterable<ProductOption>.asInventoryKeys(): Set<OptionInventoryKey> {
    return mapToInventoryKeys(
        productTokenSelector = { productToken },
        optionTokenSelector = { token },
    )
}
