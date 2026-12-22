package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProduct
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@MiskTest(startService = true)
@Singleton
internal class CaseSizeSyncFaireBrandProductHibernateListenerTest @Inject constructor() {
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
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `should publish inventory and price jobs when unit multiplier changes and brand is in CASE mode`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        enableInventoryAndPriceSync()
        updateShopifySellingMethod(ShopifySellingMethod.CASE)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        updateUnitMultiplier(faireProduct)

        val inventoryJobs = jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(inventoryJobs).hasSize(1)
        with(inventoryJobs.single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductOptionIds).hasSize(2)
        }

        val priceJobs = jobPublisher.publishedJobs<FaireBrandPricePusherJob>()
        assertThat(priceJobs).hasSize(1)
        with(priceJobs.single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(faireProductId).isEqualTo(
                transactor.callReplicaReadOnly { session ->
                    FaireBrandProductQueries.findByTokenOrNull(session, faireProduct.token!!.toToken())!!.id
                },
            )
            assertThat(optionMatchIds).hasSize(2)
        }
    }

    @Test
    fun `should publish inventory and price jobs when unit multiplier changes and brand is in MIXED mode`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        enableInventoryAndPriceSync()
        updateShopifySellingMethod(ShopifySellingMethod.MIXED)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        updateUnitMultiplier(faireProduct)

        val inventoryJobs = jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(inventoryJobs).hasSize(1)
        with(inventoryJobs.single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(posProductOptionIds).hasSize(2)
        }

        val priceJobs = jobPublisher.publishedJobs<FaireBrandPricePusherJob>()
        assertThat(priceJobs).hasSize(1)
        with(priceJobs.single()) {
            assertThat(identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
            assertThat(faireProductId).isEqualTo(
                transactor.callReplicaReadOnly { session ->
                    FaireBrandProductQueries.findByTokenOrNull(session, faireProduct.token!!.toToken())!!.id
                },
            )
            assertThat(optionMatchIds).hasSize(2)
        }
    }

    @Test
    fun `should not publish jobs when unit multiplier changes but brand is in UNIT mode`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        enableInventoryAndPriceSync()

        transactor.callPrimary { session ->
            val dbBrandLink = session.load<DbBrandLink>(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.shopifySellingMethod).isEqualTo(ShopifySellingMethod.UNIT)
        }

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        updateUnitMultiplier(faireProduct)

        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `should only publish inventory job when price sync is disabled`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = true,
                    pushPrices = false,
                ),
            ),
        )

        updateShopifySellingMethod(ShopifySellingMethod.CASE)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        updateUnitMultiplier(faireProduct)

        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).hasSize(1)
        assertThat(jobPublisher.publishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `should only publish price job when inventory sync is disabled`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = false,
                    pushPrices = true,
                ),
            ),
        )

        updateShopifySellingMethod(ShopifySellingMethod.CASE)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        updateUnitMultiplier(faireProduct)

        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<FaireBrandPricePusherJob>()).hasSize(1)
    }

    @Test
    fun `should not publish jobs when non-unitMultiplier properties change`() {
        val (_, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
        )

        enableInventoryAndPriceSync()
        updateShopifySellingMethod(ShopifySellingMethod.CASE)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(name = "Updated product name")
        }

        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `should not publish jobs when there are no matched options`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandsPosTester.brandToken)
        serviceEventFixture.createProductOption(
            productToken = productEvent.token,
            brandToken = brandsPosTester.brandToken,
        )

        enableInventoryAndPriceSync()
        updateShopifySellingMethod(ShopifySellingMethod.CASE)

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        serviceEventFixture.updateProduct(productEvent.token) { event ->
            event.copy(unitMultiplier = 12L)
        }

        assertThat(jobPublisher.publishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    private fun enableInventoryAndPriceSync() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    inventory_sync = true,
                    pushPrices = true,
                ),
            ),
        )
    }

    private fun updateShopifySellingMethod(sellingMethod: ShopifySellingMethod) {
        val protoSellingMethod = RetailerPosBrandLinkSettings.SellingMethod.valueOf(sellingMethod.name)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = protoSellingMethod),
            ),
        )
    }

    private fun updateUnitMultiplier(faireProduct: Product) {
        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(unitMultiplier = 12L)
        }
    }
}
