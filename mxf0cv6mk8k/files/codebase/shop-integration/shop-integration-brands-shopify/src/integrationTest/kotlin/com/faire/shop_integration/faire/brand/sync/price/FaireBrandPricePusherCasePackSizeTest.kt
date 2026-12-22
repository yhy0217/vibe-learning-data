package com.faire.shop_integration.faire.brand.sync.price

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice.Price
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.replaceVariantPresentmentPrices
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.configureIndexedFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPricePusherCasePackSizeTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        posLinkToken = brandsPosTester.posLinkToken!!
        posLinkId = brandsPosTester.posLinkId!!

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        // Disable auto product creation to rely on SKU matching
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.shopCurrency = "USD"
        shopifyClient.addLocation("USA")
        shopifyIntegrationTester.runPullTasks()
    }

    @Test
    fun `UNIT mode - prices are not normalized regardless of case size`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT)

        val testProducts = createProductWithCaseSize(caseSize = 12)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "24.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(12_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(24_00L)
        }
    }

    @Test
    fun `CASE mode - prices are normalized by dividing by case size`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        val testProducts = createProductWithCaseSize(caseSize = 6)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "24.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(2_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(4_00L)
        }
    }

    @Test
    fun `CASE mode - prices are rounded up after division`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        val testProducts = createProductWithCaseSize(caseSize = 7)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "25.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // CASE mode with rounding
            // Wholesale: ceil((25.00 * 50%) / 7) = ceil(12.50 / 7) = ceil(1.7857...) = $1.79
            // Retail: ceil(25.00 / 7) = ceil(3.5714...) = $3.58
            assertThat(wholesalePrice?.amountCents).isEqualTo(179)
            assertThat(retailPrice?.amountCents).isEqualTo(358)
        }
    }

    @Test
    fun `CASE mode with large case size - prices are normalized correctly`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        val testProducts = createProductWithCaseSize(caseSize = 144)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "288.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // CASE mode: normalize by case size
            // Wholesale: ceil((288.00 * 50%) / 144) = ceil(144.00 / 144) = $1.00
            // Retail: ceil(288.00 / 144) = ceil(2.00) = $2.00
            assertThat(wholesalePrice?.amountCents).isEqualTo(1_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(2_00L)
        }
    }

    @Test
    fun `MIXED mode - behaves like CASE mode`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.MIXED)

        val testProducts = createProductWithCaseSize(caseSize = 10)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "30.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // MIXED mode in M1: normalize by case size
            // Wholesale: ceil((30.00 * 50%) / 10) = ceil(15.00 / 10) = ceil(1.50) = $1.50
            // Retail: ceil(30.00 / 10) = ceil(3.00) = $3.00
            assertThat(wholesalePrice?.amountCents).isEqualTo(1_50L)
            assertThat(retailPrice?.amountCents).isEqualTo(3_00L)
        }
    }

    @Test
    fun `CASE mode with unitMultiplier = 1 - prices are not normalized`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        val testProducts = createProductWithCaseSize(caseSize = 1)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "10.00")

        val updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // Case size = 1: no effective normalization
            // Wholesale: 10.00 * 50% = $5.00
            // Retail: $10.00
            assertThat(wholesalePrice?.amountCents).isEqualTo(5_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(10_00L)
        }
    }

    @Test
    fun `changing from UNIT to CASE mode triggers price resync with normalization`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT)

        val testProducts = createProductWithCaseSize(caseSize = 4)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "20.00")

        var updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(10_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(20_00L)
        }

        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        updateShopifyPrice(shopifyProduct, "24.00")

        updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // Wholesale: ceil((24.00 * 50%) / 4) = ceil(12.00 / 4) = ceil(3.00) = $3.00
            // Retail: ceil(24.00 / 4) = ceil(6.00) = $6.00
            assertThat(wholesalePrice?.amountCents).isEqualTo(3_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(6_00L)
        }
    }

    @Test
    fun `changing selling method without price update triggers price recalculation`() {
        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT)

        val testProducts = createProductWithCaseSize(caseSize = 6)
        val shopifyProduct = testProducts.shopifyProduct

        updateShopifyPrice(shopifyProduct, "30.00")

        var updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            assertThat(wholesalePrice?.amountCents).isEqualTo(15_00L)
            assertThat(retailPrice?.amountCents).isEqualTo(30_00L)
        }

        updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.CASE)

        clock.advance(1, TimeUnit.MINUTES)
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        updatedFaireProduct = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(updatedFaireProduct.options.first().prices.single()) {
            // Wholesale: ceil((30.00 * 50%) / 6) = ceil(15.00 / 6) = ceil(2.50) = $2.50
            // Retail: ceil(30.00 / 6) = ceil(5.00) = $5.00
            assertThat(wholesalePrice?.amountCents).isEqualTo(2_50L)
            assertThat(retailPrice?.amountCents).isEqualTo(5_00L)
        }
    }

    private data class TestProductPair(
        val faireProduct: Product,
        val shopifyProduct: ShopifyProduct,
    )

    private fun createProductWithCaseSize(caseSize: Int?): TestProductPair {
        val productIndex = clock.currentTimeMillis().toInt()

        val faireProduct = productBuilderProvider.get()
            .configureIndexedFaireProduct(
                productIndex = productIndex,
                numberOfOptions = 1,
                unitMultiplier = caseSize?.toLong() ?: 1L,
            )
            .build(brandsPosTester.brandToken)

        val shopifyProductToBuild = TestShopifyProductFactory.buildShopifyProduct(
            productIndex = productIndex,
            numberOfVariants = 1,
        )
        val shopifyProduct = shopifyClient.addProduct(shopifyProductToBuild)

        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        return TestProductPair(faireProduct, shopifyProduct)
    }

    private fun updateShopifyPrice(shopifyProduct: ShopifyProduct, priceAmount: String) {
        shopifyClient.updateProduct(
            product = shopifyProduct.replaceVariantPresentmentPrices(
                listOf(
                    PresentmentPrice(
                        Price(
                            amount = priceAmount,
                            currencyCode = "USD",
                        ),
                    ),
                ),
            ),
            enrich = false,
            populateInventoryItems = false,
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()
    }

    private fun updateShopifySellingMethod(sellingMethod: DbBrandLink.ShopifySellingMethod) {
        val protoSellingMethod = RetailerPosBrandLinkSettings.SellingMethod.valueOf(sellingMethod.name)
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = protoSellingMethod),
            ),
        )
    }
}
