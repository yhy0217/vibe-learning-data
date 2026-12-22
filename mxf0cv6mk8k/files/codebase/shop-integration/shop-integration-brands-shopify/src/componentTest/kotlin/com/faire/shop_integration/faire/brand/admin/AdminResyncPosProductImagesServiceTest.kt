package com.faire.shop_integration.faire.brand.admin

import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.brand.BrandLinkScoping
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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminResyncPosProductImagesServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var adminResyncPosProductImagesService: AdminResyncPosProductImagesService

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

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

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken

        enableImageSync()
    }

    @Test
    fun `throws error when brand link does not exist`() {
        val fakeBrandToken = "b_XXXXXXX".toToken<BRAND>()
        assertThatThrownBy {
            resyncImages(
                brandToken = fakeBrandToken,
                externalId = "111",
            )
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `throws error when product external id does not exist`() {
        val invalidId = "invalidId"
        assertThatThrownBy {
            resyncImages(
                brandToken = brandToken,
                externalId = invalidId,
            )
        }.isBadRequest("No POS product found with external ID: invalidId")
    }

    @Test
    fun `throws error when brand link is not active`() {
        val unlinkedBrandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("unlinked-store-id")
            .skipLinking()
            .buildBrandTester()

        assertThatThrownBy {
            resyncImages(
                brandToken = unlinkedBrandTester.brandToken,
                externalId = "123",
            )
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `throws error when brand hasn't finished onboarding`() {
        val incompleteOnboardingTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("incomplete-onboarding-store-id")
            .buildBrandTester()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            incompleteOnboardingTester.getShopifyClient().createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = 123,
                    numberOfVariants = 1,
                ),
            )
        }

        assertThatThrownBy {
            resyncImages(
                brandToken = incompleteOnboardingTester.brandToken,
                externalId = "123",
            )
        }.isBadRequest(
            "POS product with external ID 123 is not eligible for image resync: " +
                "Brand hasn't finished integration onboarding flow yet.",
        )
    }

    @Test
    fun `throws error when image sync is disabled`() {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = 123,
                    numberOfVariants = 1,
                ),
            )
        }

        disableImageSync()

        assertThatThrownBy {
            resyncImages(
                brandToken = brandToken,
                externalId = "123",
            )
        }.isBadRequest(
            "POS product with external ID 123 is not eligible for image resync: Brand " +
                "does not have product image sync enabled.",
        )
    }

    @Test
    fun `throws error when product has no matches`() {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = 123,
                    numberOfVariants = 1,
                ),
            )
        }

        brandsPosTester.directlyCallUnlinkMatchesAction()

        assertThatThrownBy {
            resyncImages(
                brandToken = brandToken,
                externalId = "123",
            )
        }.satisfies { exception ->
            assertThat(exception).isInstanceOf<BadRequestException>()
            assertThat(exception.message).contains("POS product with external ID 123 is not eligible for image resync:")
            assertThat(exception.message).contains("has no matches")
        }
    }

    @Test
    fun `successfully publishes job for valid product`() {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(
                    productId = 123,
                    numberOfVariants = 1,
                ),
            )
        }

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

    private fun resyncImages(brandToken: Token<BRAND>, externalId: String) {
        linkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            adminResyncPosProductImagesService.resyncPosProductImageByExternalId(externalId)
        }
    }

    private fun disableImageSync() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.disablePushImages()
            session.update(dbBrandLink)
        }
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
