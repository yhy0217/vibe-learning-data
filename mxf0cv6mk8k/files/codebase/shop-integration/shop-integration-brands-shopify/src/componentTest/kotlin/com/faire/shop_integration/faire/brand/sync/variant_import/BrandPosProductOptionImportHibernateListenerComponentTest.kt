package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProductOption
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
@MiskTest(startService = false)
@Singleton
internal class BrandPosProductOptionImportHibernateListenerComponentTest @Inject constructor() {
    @MiskTestModule
    internal val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    /**
     * Conditions are:
     * - POS product option import is enabled for the brand
     * - There's an active brand link for the brand
     * - There is a single matched POS product
     */
    @Test
    fun `should publish job when product options are added and all conditions are met`() {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
        serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        val publishedJobs = jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isEqualTo(getPosProductId(externalId = posProduct.id!!))
        }
    }

    @Test
    fun `should publish job when product option variations are added and all conditions are met`() {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
        // Create a new option with multiple variations, triggering POST_INSERT on DbFaireBrandProductOptionVariation
        serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Size", value = "Small"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "Large"),
            ),
        )

        val publishedJobs = jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isEqualTo(getPosProductId(externalId = posProduct.id!!))
        }
    }

    @Test
    fun `should publish job when product option variations are removed and all conditions are met`() {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        // Create a new option with two variations
        val newOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Size", value = "Small"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "Large"),
            ),
        )
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        // Now remove a variation, triggering POST_DELETE on DbFaireBrandProductOptionVariation
        serviceEventFixture.updateProductOption(newOptionEvent.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Size", value = "Small"),
                ),
            )
        }

        val publishedJobs = jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isEqualTo(getPosProductId(externalId = posProduct.id!!))
        }
    }

    @Test
    fun `should publish job when product options are soft deleted and conditions are met`() {
        val (posProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        val newOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        // Soft-delete the option, triggering POST_UPDATE with a lifecycle_state change
        serviceEventFixture.updateProductOption(newOptionEvent.token) { event ->
            event.copy(lifecycleState = LifecycleState.SOFT_DELETED)
        }

        val publishedJobs = jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductId).isEqualTo(getPosProductId(externalId = posProduct.id!!))
        }
    }

    @Test
    fun `should not publish job when irrelevant product option properties are updated and all conditions are met`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        val newOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            brandCode = "original-sku",
        )
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        // Update an irrelevant property (SKU/brandCode) — no relevant DB columns change
        serviceEventFixture.updateProductOption(newOptionEvent.token) { event ->
            event.copy(brandCode = "A NEW SKU")
        }

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `should not publish job when there's no active brand link for the brand`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )
        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()

        brandsPosTester.unlinkPos()

        serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `should not publish job when there's no matched pos product id`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 1,
        )

        // unmatch existing option
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )

        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
        serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `should not publish job when there are multiple matched pos product ids`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandsPosTester.getShopifyClient().addProduct()
        }

        // match one of the Faire options to the second Shopify product
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.last().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id!!.toString(),
            matchStatus = ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )

        jobPublisher.clearJobs<TriggerBrandPosProductOptionImportJob>()
        serviceEventFixture.createProductOption(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        assertThat(jobPublisher.publishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    private fun getPosProductId(externalId: Long): Id<DbPosProduct> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, externalId.toString()).id
        }
    }
}
