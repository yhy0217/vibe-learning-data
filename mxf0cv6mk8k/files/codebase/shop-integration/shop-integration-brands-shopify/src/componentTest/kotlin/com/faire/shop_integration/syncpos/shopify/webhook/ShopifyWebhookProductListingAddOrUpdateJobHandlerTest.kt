package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductListing
import com.faire.proto.shopify.ShopifyProductListingWebhookBody
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.shopify_sales_channel.ShopifyWebhookProductListingRemoveJobHandler
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val SHOPIFY_PRODUCT_ID = 1L
private const val OTHER_SHOPIFY_PRODUCT_ID = 2L
private const val RELISTED_PRODUCT_TITLE = "relisted product"

/**
 * Covers when [ShopifyWebhookProductListingAddOrUpdateJobHandler] fetches and saves the listed product itself and when
 * it leaves it to the store-wide product pull.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyWebhookProductListingAddOrUpdateJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var linkScoping: PosLinkScoping

    @Inject
    private lateinit var handler: ShopifyWebhookProductListingAddOrUpdateJobHandler

    @Inject
    private lateinit var removeHandler: ShopifyWebhookProductListingRemoveJobHandler

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        jobPublisher.clearDelayedJobQueue()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().buildBrandTester()
    }

    @AfterEach
    fun tearDown() {
        productsGraphQLClient.failOnGetProductsPage = null
    }

    @Test
    fun `saves a product that is missing locally`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))

        assertThat(handleListingWebhook().state).isEqualTo(RunState.DONE)

        assertThat(isPosProductDeleted()).isFalse()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
    }

    @Test
    fun `does not fetch a product that is already saved and not deleted`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
        productsGraphQLClient.getProductsRequests.clear()

        assertThat(handleListingWebhook().state).isEqualTo(RunState.DONE)

        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
    }

    @Test
    fun `keeps a product deleted while it is unpublished on the Faire channel`() {
        addThenUnlistProduct()

        clock.advance(1, TimeUnit.MINUTES)
        handleListingWebhook()

        assertThat(isPosProductDeleted()).isTrue()
    }

    @Test
    fun `relies on the store-wide product pull when the product fetch is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210, false)
        addThenUnlistProduct()

        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        handleListingWebhook()

        assertThat(isPosProductDeleted()).isTrue()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
    }

    @Test
    fun `relies on the store-wide product pull when the product fetch fails`() {
        addThenUnlistProduct()

        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        productsGraphQLClient.failOnGetProductsPage = 1

        assertThat(handleListingWebhook().state).isEqualTo(RunState.DONE)

        assertThat(isPosProductDeleted()).isTrue()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
    }

    @Test
    fun `saves a soft-deleted product from a re-list webhook without moving the pull cursor`() {
        addThenUnlistProduct()
        val pullCursorBeforeRelist = findProductPullCursor()
        assertThat(countProductLinkingPickerResults(RELISTED_PRODUCT_TITLE)).isEqualTo(0)

        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        assertThat(handleListingWebhook().state).isEqualTo(RunState.DONE)

        assertThat(isPosProductDeleted()).isFalse()
        assertThat(findProductPullCursor()).isEqualTo(pullCursorBeforeRelist)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
        assertThat(countProductLinkingPickerResults(RELISTED_PRODUCT_TITLE)).isEqualTo(1)
    }

    @Test
    fun `saves the product when the webhook is skipped because the pull cursor is already past it`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        jobPublisher.clearDelayedJobQueue()
        movePullCursorTo(clock.currentInstant().plusSeconds(100))

        assertThat(handleListingWebhook().state).isEqualTo(RunState.SKIPPED)

        assertThat(isPosProductDeleted()).isFalse()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(0)
    }

    @Test
    fun `saves the product when the webhook is skipped because a store-wide pull is already queued`() {
        addThenUnlistProduct()
        shopifyClient.listProduct(SHOPIFY_PRODUCT_ID)
        jobPublisher.clearDelayedJobQueue()
        clock.advance(1, TimeUnit.MINUTES)
        assertThat(handleListingWebhook(productId = OTHER_SHOPIFY_PRODUCT_ID).state).isEqualTo(RunState.DONE)

        clock.advance(1, TimeUnit.SECONDS)
        assertThat(handleListingWebhook().state).isEqualTo(RunState.SKIPPED)

        assertThat(isPosProductDeleted()).isFalse()
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)
    }

    @Test
    fun `fetches nothing when the webhook names no product`() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID))
        productsGraphQLClient.getProductsRequests.clear()

        val job = ShopifyWebhookProductListingAddOrUpdateJob(
            merchantId = brandsPosTester.posMerchantId,
            event = ShopifyProductListingWebhookBody(
                productListing = ShopifyProductListing(updatedAt = clock.currentInstant().toShopifyApiTimeString()),
            ),
            app = SHOPIFY_SALES_CHANNEL_APP,
        )
        val jobRun = linkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = true) {
            handler.handleForPosLink(job)
        }

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(productsGraphQLClient.getProductsRequests).isEmpty()
    }

    private fun addThenUnlistProduct() {
        clock.advance(1, TimeUnit.MINUTES)
        shopifyClient.addProduct(ShopifyProduct(id = SHOPIFY_PRODUCT_ID, title = RELISTED_PRODUCT_TITLE))
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
        assertThat(isPosProductDeleted()).isFalse()

        shopifyClient.unlistProduct(SHOPIFY_PRODUCT_ID)
        linkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = true) {
            removeHandler.handleForPosLink(
                ShopifyWebhookProductListingRemoveJob(
                    merchantId = brandsPosTester.posMerchantId,
                    event = listingWebhookBody(),
                    app = SHOPIFY_SALES_CHANNEL_APP,
                ),
            )
        }
        assertThat(isPosProductDeleted()).isTrue()
    }

    private fun handleListingWebhook(productId: Long = SHOPIFY_PRODUCT_ID): JobRun {
        val job = ShopifyWebhookProductListingAddOrUpdateJob(
            merchantId = brandsPosTester.posMerchantId,
            event = listingWebhookBody(productId),
            app = SHOPIFY_SALES_CHANNEL_APP,
        )
        return linkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = true) {
            handler.handleForPosLink(job)
        }
    }

    private fun listingWebhookBody(productId: Long = SHOPIFY_PRODUCT_ID): ShopifyProductListingWebhookBody {
        return ShopifyProductListingWebhookBody(
            productListing = ShopifyProductListing(
                productId = productId,
                updatedAt = clock.currentInstant().toShopifyApiTimeString(),
            ),
        )
    }

    private fun isPosProductDeleted(): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = SHOPIFY_PRODUCT_ID.toString(),
            ).deleted
        }
    }

    private fun findProductPullCursor(): Instant? {
        return transactor.callPrimaryReadOnly { session ->
            TimestampIteratorQueries.nextMinTimeByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.posLinkToken!!,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
        }
    }

    private fun movePullCursorTo(nextMinTime: Instant) {
        transactor.callPrimary { session ->
            val timestampIterator = TimestampIteratorQueries.findByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.posLinkToken!!,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )!!
            timestampIterator.setNextMinTime(nextMinTime = nextMinTime, now = clock.currentInstant())
            session.update(timestampIterator)
        }
    }

    private fun countProductLinkingPickerResults(query: String): Int {
        return transactor.callPrimaryReadOnly { session ->
            PosProductOptionQueries.searchProducts(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                query = query,
                maxResults = 10,
                searchBy = PosProductOptionSearchBy.PRODUCT_NAME,
            ).size
        }
    }
}
