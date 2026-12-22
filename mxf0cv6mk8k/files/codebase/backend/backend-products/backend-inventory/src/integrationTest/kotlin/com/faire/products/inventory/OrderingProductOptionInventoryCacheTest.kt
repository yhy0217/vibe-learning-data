package com.faire.products.inventory

import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.redis.FakeRedisClient
import com.faire.product.getProductFromV2ApiInV1Format
import com.faire.products.inventory.OrderingProductInventorySetting.REDIS_INVENTORY_CACHE_TTL
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.settings.types.DurationValue.Companion.toDurationValue
import com.faire.test.RunJobs
import com.faire.test.asserts.containsExactly
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class OrderingProductOptionInventoryCacheTest {

    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var orderingProductInventoryCache: OrderingProductInventoryCache

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioFactory: BrandWithInventoryProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: Product
    private lateinit var availableProductOption: ProductOption
    private lateinit var optionToken: Token<PRODUCT_OPTION>
    private lateinit var initialUpdatedAt: DateTime

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        retailerUser = testScenario.retailerUser
        product = testScenario.product
        availableProductOption = testScenario.availableProductOption

        optionToken = availableProductOption.token!!.toToken()
        initialUpdatedAt = clock.currentDateTime()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandUser.getBrandToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = availableProductOption.token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandUser.getBrandToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = testScenario.unavailableProductOption.token!!.toToken(),
            onHandQuantity = InventoryQuantity.Untracked,
        )

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandUser.getBrandToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = testScenario.oversoldProductOption.token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(-10L),
        )

        redisClient.reset()
        populateCacheViaFetch()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `reading inventory values populates the cache`() {
        redisClient.reset()
        populateCacheViaFetch()

        val initialFromCache = orderingProductInventoryCache.readCacheValues(setOf(optionToken))
        assertThat(initialFromCache).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `cache expires after expiry time passes`() {
        assertThat(readFromCache(optionToken)).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(10), initialUpdatedAt),
        )

        // *really* make sure the cache is empty
        clock.advance(100, TimeUnit.DAYS)
        assertThat(readFromCache(optionToken)).isEmpty()

        // set the TTL to a reasonable, known time. Redis will not _change_ an existing entries TTL, only
        // update new ones.
        val ttlDuration = Duration.ofMinutes(10)
        settingsMutator.writeSingleValue(REDIS_INVENTORY_CACHE_TTL, ttlDuration.toDurationValue())
        orderingProductInventoryCache.setCacheTTL(ttlDuration)

        // repopulate it
        populateCacheViaFetch()

        // verify it's present
        assertThat(readFromCache(optionToken)).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(10), initialUpdatedAt),
        )

        // Move one second past the TTL, TTL is an inclusive bound
        clock.advance(ttlDuration + Duration.ofSeconds(1))

        // now we expect it's empty
        assertThat(readFromCache(optionToken)).isEmpty()

        populateCacheViaFetch()

        assertThat(readFromCache(optionToken)).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(10), initialUpdatedAt),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `updating inventory invalidates the cache`() {
        assertThat(readFromCache(optionToken)).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(10), initialUpdatedAt),
        )

        clock.advance(5, TimeUnit.DAYS)

        val updatedAt = clock.currentDateTime()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandUser.getBrandToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = optionToken,
            onHandQuantity = InventoryQuantity.Quantity(20L),
        )

        // Updating _invalidates_ but does not repopulate
        assertThat(readFromCache(optionToken)).isEmpty()

        populateCacheViaFetch()

        assertThat(readFromCache(optionToken)).containsExactly(
            optionToken to InventoryInformation(InventoryQuantity.Quantity(20), updatedAt),
        )
    }

    private fun readFromCache(token: Token<PRODUCT_OPTION>): Map<Token<PRODUCT_OPTION>, InventoryInformation> {
        return orderingProductInventoryCache.readCacheValues(setOf(token))
    }

    private fun populateCacheViaFetch() {
        retailerUser.getProductFromV2ApiInV1Format(product.token!!)
    }
}
