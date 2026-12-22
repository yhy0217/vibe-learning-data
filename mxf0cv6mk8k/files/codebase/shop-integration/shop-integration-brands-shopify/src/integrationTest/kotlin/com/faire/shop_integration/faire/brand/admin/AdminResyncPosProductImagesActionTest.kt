package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.ResyncBrandPosProductImagesRequest
import com.faire.shop_integration.ResyncBrandPosProductImagesResponse
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Error-path and business-logic coverage for [AdminResyncPosProductImagesAction] lives in the cheaper
 * [AdminResyncPosProductImagesServiceTest] component test, which exercises [AdminResyncPosProductImagesService]
 * directly without the HTTP/Action stack. This class keeps the minimum viable integration coverage proving the
 * endpoint itself is wired correctly end-to-end.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResyncPosProductImagesActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var adminResyncPosProductImagesAction: AdminResyncPosProductImagesAction

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken

        enableImageSync()
    }

    @Test
    fun `resync successfully publishes job for valid product`() {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = 123,
                    numberOfVariants = 1,
                ),
            )
        }

        // Clear jobs published during product creation
        jobPublisher.clearJobs<FaireProductImagesChangedJob>()

        resyncImages(
            brandToken = brandToken,
            externalId = "123",
        )

        val publishedJobs = jobPublisher.publishedJobs<FaireProductImagesChangedJob>()
        assertThat(publishedJobs).hasSize(1)

        with(publishedJobs[0]) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isNotNull()
            assertThat(changeSet).isNull()
            assertThat(pushAllImages).isTrue()
        }
    }

    private fun resyncImages(
        brandToken: Token<BRAND>,
        externalId: String,
    ): ResyncBrandPosProductImagesResponse {
        return adminResyncPosProductImagesAction.resyncImages(
            brandToken = brandToken,
            externalId = externalId,
            request = ResyncBrandPosProductImagesRequest(),
        )
    }

    private fun enableImageSync() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            val now = clock.currentInstant()
            dbBrandLink.enablePushImages(now)
            dbBrandLink.enableContentSyncMaster(now)
            session.update(dbBrandLink)
        }
    }
}
