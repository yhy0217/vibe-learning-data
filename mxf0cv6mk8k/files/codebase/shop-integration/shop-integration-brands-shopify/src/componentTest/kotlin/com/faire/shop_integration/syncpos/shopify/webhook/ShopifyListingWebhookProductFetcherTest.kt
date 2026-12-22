package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductListing
import com.faire.proto.shopify.ShopifyProductListingWebhookBody
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.shopify_sales_channel.ShopifyWebhookProductListingRemoveJobHandler
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.CostExtension
import com.faire.shop_integration.syncpos.shopify.client.ShopifySearchQuery
import com.faire.shop_integration.syncpos.shopify.client.ThrottleStatus
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyListingWebhookProductFetchMetric.Outcome
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SHOPIFY_PRODUCT_ID = 1L
private const val OTHER_SHOPIFY_PRODUCT_ID = 2L
private const val MAX_PRODUCT_FETCH_RATE_LIMIT_ACQUIRES = 10_000
private const val ENABLED_SEGMENT = "enabled"

private val THROTTLED_COST = CostExtension(
    requestedQueryCost = 1000,
    actualQueryCost = null,
    throttleStatus = ThrottleStatus(maximumAvailable = 2000.0, currentlyAvailable = 712.0, restoreRate = 100.0),
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyListingWebhookProductFetcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var fetcher: ShopifyListingWebhookProductFetcher

    @Inject
    private lateinit var productFetchRateLimiter: ShopifyListingWebhookProductFetchRateLimiter

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var graphQLKtorClient: FakeGraphQLKtorClient

    @Inject
    private lateinit var productPullerJobHandler: ShopifyProductPullerJobHandler

    @Inject
    private lateinit var removeHandler: ShopifyWebhookProductListingRemoveJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var linkScoping: PosLinkScoping

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().buildBrandTester()
    }

    @AfterEach
    fun tearDown() {
        productsGraphQLClient.reset()
        graphQLKtorClient.throttleNextRequests.clear()
    }

    @Test
    fun `saves a re-listed product by requesting only that product`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isEqualTo(Outcome.SAVED)

        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isFalse()
        with(productsGraphQLClient.getProductsRequests.single()) {
            assertThat(numProducts).isEqualTo(1)
            assertThat(query).isEqualTo(
                ShopifySearchQuery.Builder().addEq(ShopifySearchQuery.Field.Id, SHOPIFY_PRODUCT_ID).build().toString(),
            )
        }
        assertThatOutcomeRecordedOnce(Outcome.SAVED)
    }

    @Test
    fun `saves only the requested product when the store has several products`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = OTHER_SHOPIFY_PRODUCT_ID))
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))

        assertThat(fetch()).isEqualTo(Outcome.SAVED)

        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isFalse()
        assertThat(findPosProductDeleted(OTHER_SHOPIFY_PRODUCT_ID)).isNull()
    }

    @Test
    fun `reports not found when Shopify does not return the product`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = OTHER_SHOPIFY_PRODUCT_ID))

        assertThat(fetch()).isEqualTo(Outcome.NOT_FOUND)

        assertThat(findPosProductDeleted(SHOPIFY_PRODUCT_ID)).isNull()
        assertThat(findPosProductDeleted(OTHER_SHOPIFY_PRODUCT_ID)).isNull()
        assertThatOutcomeRecordedOnce(Outcome.NOT_FOUND)
    }

    @Test
    fun `keeps a product deleted while it is unpublished on the Faire channel`() {
        addThenUnlistProduct()

        assertThat(fetch()).isEqualTo(Outcome.UNPUBLISHED)

        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
        assertThatOutcomeRecordedOnce(Outcome.UNPUBLISHED)
    }

    @Test
    fun `gives up without waiting or retrying when Shopify throttles the request`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        graphQLKtorClient.throttleNextRequests += THROTTLED_COST
        val timeBeforeFetch = clock.currentInstant()

        assertThat(fetch()).isEqualTo(Outcome.THROTTLED)

        assertThat(clock.currentInstant()).isEqualTo(timeBeforeFetch)
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
        assertThatOutcomeRecordedOnce(Outcome.THROTTLED)
    }

    @Test
    fun `skips the fetch when over the per-link cap`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        exhaustProductFetchRateLimit()
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isEqualTo(Outcome.CAPPED)

        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
        assertThatOutcomeRecordedOnce(Outcome.CAPPED)
    }

    @Test
    fun `does nothing while the setting is off`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210, false)
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isNull()

        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
    }

    @Test
    fun `fetches only for POS links the setting is on for`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        settingsMutator.writeConfiguration(ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210) {
            segments {
                testSegment(ENABLED_SEGMENT) { directValue = true }
                default { directValue = false }
            }
        }
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isNull()
        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()

        settingsMutator.override(
            identifier = brandsPosTester.posLinkToken!!,
            setting = ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210,
            overrideBucketName = ENABLED_SEGMENT,
        )

        assertThat(fetch()).isEqualTo(Outcome.SAVED)
    }

    @Test
    fun `skips the fetch for a product that exists and is not deleted`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isFalse()
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isEqualTo(Outcome.ALREADY_PRESENT)

        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()
        assertThatOutcomeRecordedOnce(Outcome.ALREADY_PRESENT)
    }

    @Test
    fun `makes one attempt when Shopify fails the request`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        productsGraphQLClient.failOnGetProductsPage = 1
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(fetch()).isEqualTo(Outcome.FAILED)

        assertThat(productsGraphQLClient.getProductsRequests).hasSize(1)
    }

    @Test
    fun `neither creates nor undeletes a product that is unpublished on the Faire channel`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))
        shopifyClient.unlistProduct(SHOPIFY_PRODUCT_ID)

        assertThat(fetch()).isEqualTo(Outcome.UNPUBLISHED)

        assertThat(findPosProductDeleted(SHOPIFY_PRODUCT_ID)).isNull()
    }

    @Test
    fun `a store-wide pull still retries after a fetch gave up on a throttle`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        graphQLKtorClient.throttleNextRequests += THROTTLED_COST
        assertThat(fetch()).isEqualTo(Outcome.THROTTLED)
        graphQLKtorClient.throttleNextRequests += THROTTLED_COST

        assertThat(runStoreWidePull().state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `reports a failed fetch instead of throwing`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        productsGraphQLClient.failOnGetProductsPage = 1

        assertThat(fetch()).isEqualTo(Outcome.FAILED)

        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
        assertThatOutcomeRecordedOnce(Outcome.FAILED)
    }

    private fun fetch(): Outcome? {
        return linkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = true) {
            fetcher.fetchIfMissingOrDeleted(
                posLinkId = brandsPosTester.posLinkId!!,
                posLinkToken = brandsPosTester.posLinkToken!!,
                productId = SHOPIFY_PRODUCT_ID,
            )
        }
    }

    private fun runStoreWidePull(): JobRun {
        return productPullerJobHandler.handle(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
    }

    private fun addThenUnlistProduct() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isFalse()

        shopifyClient.unlistProduct(SHOPIFY_PRODUCT_ID)
        linkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = true) {
            removeHandler.handleForPosLink(
                ShopifyWebhookProductListingRemoveJob(
                    merchantId = brandsPosTester.posMerchantId,
                    event = ShopifyProductListingWebhookBody(
                        productListing = ShopifyProductListing(
                            productId = SHOPIFY_PRODUCT_ID,
                            updatedAt = clock.currentInstant().toShopifyApiTimeString(),
                        ),
                    ),
                    app = SHOPIFY_SALES_CHANNEL_APP,
                ),
            )
        }
        assertThat(isPosProductDeleted(SHOPIFY_PRODUCT_ID)).isTrue()
    }

    private fun isPosProductDeleted(productId: Long): Boolean = findPosProductDeleted(productId)!!

    private fun findPosProductDeleted(productId: Long): Boolean? {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = productId.toString(),
            )?.deleted
        }
    }

    private fun exhaustProductFetchRateLimit() {
        val posLinkToken = brandsPosTester.posLinkToken!!
        val acquiredCount = generateSequence { productFetchRateLimiter.tryAcquire(posLinkToken) }
            .takeWhile { it }
            .take(MAX_PRODUCT_FETCH_RATE_LIMIT_ACQUIRES)
            .count()
        assertThat(acquiredCount).isLessThan(MAX_PRODUCT_FETCH_RATE_LIMIT_ACQUIRES)
    }

    private fun assertThatOutcomeRecordedOnce(outcome: Outcome) {
        assertThatMetric(ShopifyListingWebhookProductFetchMetric)
            .withLabels(ShopifyListingWebhookProductFetchMetric.Labels.OUTCOME withValue outcome)
            .hasCountOf(1)
    }
}
