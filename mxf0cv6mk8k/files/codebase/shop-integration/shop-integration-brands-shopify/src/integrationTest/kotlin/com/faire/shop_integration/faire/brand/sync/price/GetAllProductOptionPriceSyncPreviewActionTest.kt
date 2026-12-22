package com.faire.shop_integration.faire.brand.sync.price

import com.faire.api.isBadRequest
import com.faire.common.SecureRandomString
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.ProductPriceSettings
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.GetAllProductOptionPriceSyncPreviewRequest
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.RetailerPosBrandLinkSettings.SellingMethod
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit
import org.joda.money.CurrencyUnit as JodaCurrencyUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
/**
 * Tests in this class set up brands with Shopify sync enabled but [pushPrices] disabled, modeling a brand that has
 * connected their Shopify store and had products matched, but has not yet enabled price sync. This allows the preview
 * action to show the diff between current Faire prices and what they would be after sync, without the price push job
 * eagerly syncing prices during test setup.
 */
internal class GetAllProductOptionPriceSyncPreviewActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var priceSyncTestUtils: PriceSyncTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        setupBrandTester(currency = JodaCurrencyUnit.USD)
    }

    @Test
    fun `returns empty results when no products exist`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview()

        assertThat(response.productPriceSyncPreviews).isEmpty()
        assertThat(response.paginationData?.totalResults).isEqualTo(0)
        assertThat(response.paginationData?.pageCount).isEqualTo(0)
    }

    @Test
    fun `returns only LINKED products when linkedStatus is LINKED`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(brandsPosTester = brandsPosTester, numberOfProductPairs = 5)

        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Unlinked Product",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-1", price = "20.00")),
            ),
        )
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(5)
        assertThat(response.productPriceSyncPreviews).allSatisfy { preview ->
            assertThat(preview.isLinked).isTrue()
        }
        assertThat(response.paginationData?.totalResults).isEqualTo(5L)
    }

    @Test
    fun `pagination works for LINKED products`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(brandsPosTester = brandsPosTester, numberOfProductPairs = 25)

        val page1Response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 1,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )
        assertThat(page1Response.productPriceSyncPreviews).hasSize(10)
        assertThat(page1Response.paginationData?.totalResults).isEqualTo(25L)
        assertThat(page1Response.paginationData?.pageCount).isEqualTo(3L)
        assertThat(page1Response.paginationData?.pageNumber).isEqualTo(1L)

        val page2Response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 2,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )
        assertThat(page2Response.productPriceSyncPreviews).hasSize(10)
        assertThat(page2Response.paginationData?.pageNumber).isEqualTo(2L)

        val page3Response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 3,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )
        assertThat(page3Response.productPriceSyncPreviews).hasSize(5)
        assertThat(page3Response.paginationData?.pageNumber).isEqualTo(3L)
    }

    @Test
    fun `filters LINKED results by query`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        val magicString = "UniqueProductName"

        val matchingProductName = "Product with $magicString"
        val nonMatchingProductName = "Regular Product"
        val matchingProduct = createFaireProduct(name = matchingProductName)
        val nonMatchingProduct = createFaireProduct(name = nonMatchingProductName)

        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = matchingProduct.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )
        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = nonMatchingProduct.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )

        brandsPosTester.toggleAutomaticSkuMatching(true)
        shopifyClient.addProduct(
            ShopifyProduct(
                title = matchingProductName,
                variants = listOf(
                    ShopifyProductVariant(
                        sku = matchingProduct.options.single().brandCode,
                        price = "20.00",
                    ),
                ),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = nonMatchingProductName,
                variants = listOf(
                    ShopifyProductVariant(
                        sku = nonMatchingProduct.options.single().brandCode,
                        price = "20.00",
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            query = magicString,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
    }

    @Test
    fun `calculates prices correctly for LINKED products`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00",
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(previousWholesalePrice?.amountCents).isEqualTo(1000L)
            assertThat(previousRetailPrice?.amountCents).isEqualTo(2000L)
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1500L)
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
        }
    }

    @Test
    fun `applies custom margin when preserveCustomMarginOnFaire is true for LINKED products`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 3000L,
            shopifyPrice = "60.00",
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            preserveCustomMarginOnFaire = true,
            retailPricePercentage = 100,
            wholesalePricePercentage = 40,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(previousRetailPrice?.amountCents).isEqualTo(3000L)
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(6000L)
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1999L)
        }
    }

    @Test
    fun `uses shop currency when both systems have prices in shop currency for LINKED products`() {
        setupBrandTester(currency = JodaCurrencyUnit.EUR, unlinkExisting = true)
        priceSyncTestUtils.setupShopifyClient(currency = "EUR", location = "DEU")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 2000L,
            retailPriceCents = 4000L,
            shopifyPrice = "50.00",
            currency = FaireCurrencyUnit.EUR,
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(previousWholesalePrice?.currency).isEqualTo("EUR")
            assertThat(updatedWholesalePrice?.currency).isEqualTo("EUR")
            assertThat(previousRetailPrice?.currency).isEqualTo("EUR")
            assertThat(updatedRetailPrice?.currency).isEqualTo("EUR")
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(2500L)
        }
    }

    @Test
    fun `falls back to USD for LINKED products when faire has EUR and USD but shopify only has USD`() {
        setupBrandTester(currency = JodaCurrencyUnit.EUR, unlinkExisting = true)
        priceSyncTestUtils.setupShopifyClient(currency = "EUR", location = "DEU")

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        priceSyncTestUtils.syncFairePricesToDatabaseMultiCurrency(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            pricesByCurrency = listOf(
                FaireCurrencyUnit.EUR to (2000L to 4000L),
                FaireCurrencyUnit.USD to (1000L to 2000L),
            ),
        )

        priceSyncTestUtils.updateShopifyPrice(
            shopifyProduct = shopifyProduct,
            amount = "30.00",
            currencyCode = "USD",
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            assertThat(previousWholesalePrice?.currency).isEqualTo("USD")
            assertThat(updatedWholesalePrice?.currency).isEqualTo("USD")
            assertThat(previousRetailPrice?.currency).isEqualTo("USD")
            assertThat(updatedRetailPrice?.currency).isEqualTo("USD")
        }
    }

    @Test
    fun `throws error for LINKED products when no matching currency found between Faire and POS`() {
        priceSyncTestUtils.setupShopifyClient(currency = "EUR", location = "EUR")
        setupBrandTester(currency = JodaCurrencyUnit.EUR, unlinkExisting = true)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        val shopifyProduct = testProducts.shopifyProducts.single()

        // Sync Faire prices to database in USD only
        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            currency = FaireCurrencyUnit.USD,
        )

        // Set Shopify prices in EUR only (not USD) — no matching currency between systems
        priceSyncTestUtils.updateShopifyPrice(
            shopifyProduct = shopifyProduct,
            amount = "30.00",
            currencyCode = "EUR",
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val actualOptionToken = faireProduct.options.single().token!!
        assertThatThrownBy {
            brandsPosTester.getAllProductOptionPriceSyncPreview(
                linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            )
        }.isBadRequest(
            "No matching currency found for product option $actualOptionToken. " +
                "Product option needs prices in one of: EUR, USD",
        )
    }

    @Test
    fun `returns only UNLINKED products when linkedStatus is UNLINKED_ONLY`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Unlinked Product 1",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-1", price = "20.00")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Unlinked Product 2",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-2", price = "30.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(2)
        assertThat(response.productPriceSyncPreviews).allSatisfy { preview ->
            assertThat(preview.isLinked).isFalse()
        }
        assertThat(response.paginationData?.totalResults).isEqualTo(2L)
    }

    @Test
    fun `calculates prices correctly for UNLINKED products using default settings`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Unlinked Product",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-1", price = "30.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isFalse()
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(previousWholesalePrice).isNull()
            assertThat(previousRetailPrice).isNull()
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1500L)
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
        }
    }

    @Test
    fun `pagination works for UNLINKED products`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        repeat(15) { i ->
            shopifyClient.addProduct(
                ShopifyProduct(
                    title = "Unlinked Product $i",
                    variants = listOf(ShopifyProductVariant(sku = "UNLINKED-$i", price = "20.00")),
                ),
            )
        }

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val page1Response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 1,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )
        assertThat(page1Response.productPriceSyncPreviews).hasSize(10)
        assertThat(page1Response.paginationData?.totalResults).isEqualTo(15L)
        assertThat(page1Response.paginationData?.pageCount).isEqualTo(2L)
        assertThat(page1Response.paginationData?.pageNumber).isEqualTo(1L)

        val page2Response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 2,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )
        assertThat(page2Response.productPriceSyncPreviews).hasSize(5)
        assertThat(page2Response.paginationData?.pageNumber).isEqualTo(2L)
    }

    @Test
    fun `filters UNLINKED results by query on product name`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        val magicString = "SpecialUnlinkedProduct"

        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Product with $magicString in name",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-1", price = "20.00")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Regular Unlinked Product",
                variants = listOf(ShopifyProductVariant(sku = "UNLINKED-2", price = "30.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            query = magicString,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        assertThat(response.productPriceSyncPreviews.single().productName).contains(magicString)
    }

    @Test
    fun `filters results by query matching SKU`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        val matchingProduct = createFaireProduct()
        val nonMatchingProduct = createFaireProduct()

        val uniqueSku = matchingProduct.options.single().brandCode

        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = matchingProduct.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )
        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = nonMatchingProduct.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )

        brandsPosTester.toggleAutomaticSkuMatching(true)
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Product with unique SKU",
                variants = listOf(ShopifyProductVariant(sku = matchingProduct.options.single().brandCode, price = "20.00")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Product with regular SKU",
                variants = listOf(ShopifyProductVariant(sku = nonMatchingProduct.options.single().brandCode, price = "20.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            query = uniqueSku,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
    }

    @Test
    fun `displays correct unit multiplier for products with 6-pack case size`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(sellingMethod = SellingMethod.CASE),
            ),
        )

        val product = createFaireProduct(unitMultiplier = 6L)
        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = product.options.single().token!!.toToken(),
            wholesalePriceCents = 6000L,
            retailPriceCents = 12000L,
        )

        brandsPosTester.toggleAutomaticSkuMatching(true)
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "6-Pack Product",
                variants = listOf(
                    ShopifyProductVariant(
                        sku = product.options.single().brandCode,
                        price = "60.00",
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            assertThat(unitMultiplier).isEqualTo(6)
            assertThat(updatedWholesalePrice!!.amountCents).isEqualTo(5_00)
            assertThat(updatedRetailPrice!!.amountCents).isEqualTo(10_00)
        }
    }

    @Test
    fun `pagination works correctly for page beyond available pages`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(brandsPosTester = brandsPosTester, numberOfProductPairs = 5)

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            pageNumber = 10,
            pageSize = 10,
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).isEmpty()
        assertThat(response.paginationData?.totalResults).isEqualTo(5L)
        assertThat(response.paginationData?.pageCount).isEqualTo(1L)
        assertThat(response.paginationData?.pageNumber).isEqualTo(10L)
    }

    @Test
    fun `LINKED results are sorted`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        val productZ = createFaireProduct(name = "Z Product")
        val productA = createFaireProduct(name = "A Product")

        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = productZ.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )
        priceSyncTestUtils.syncFairePricesToDatabase(
            productOptionToken = productA.options.single().token!!.toToken(),
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
        )

        brandsPosTester.toggleAutomaticSkuMatching(true)
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Z Product",
                variants = listOf(ShopifyProductVariant(sku = productZ.options.single().brandCode, price = "20.00")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "A Product",
                variants = listOf(ShopifyProductVariant(sku = productA.options.single().brandCode, price = "20.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(2)
        assertThat(response.productPriceSyncPreviews.map { it.productName })
            .containsExactly("A Product", "Z Product")
    }

    @Test
    fun `UNLINKED results are sorted`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")

        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Z Unlinked Product",
                variants = listOf(ShopifyProductVariant(sku = "Z-SKU", option1 = "Z Option", price = "20.00")),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "A Unlinked Product",
                variants = listOf(ShopifyProductVariant(sku = "A-SKU", option1 = "A Option", price = "20.00")),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.UNLINKED_ONLY,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(2)
        assertThat(response.productPriceSyncPreviews.map { it.productName })
            .containsExactly("A Unlinked Product", "Z Unlinked Product")
    }

    @Test
    fun `DEFAULT_SYNCING selection produces same result as preserveCustomMarginOnFaire false`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00",
        )

        val baseResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            preserveCustomMarginOnFaire = false,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )
        val selectionResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_DEFAULT_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )

        assertThat(selectionResponse.productPriceSyncPreviews).hasSize(1)
        with(selectionResponse.productPriceSyncPreviews.single()) {
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(
                baseResponse.productPriceSyncPreviews.single().updatedWholesalePrice?.amountCents,
            )
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(
                baseResponse.productPriceSyncPreviews.single().updatedRetailPrice?.amountCents,
            )
        }
    }

    @Test
    fun `PRESERVE_MARGIN selection produces same result as preserveCustomMarginOnFaire true`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 3000L,
            shopifyPrice = "60.00",
        )

        val baseResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            preserveCustomMarginOnFaire = true,
            retailPricePercentage = 100,
            wholesalePricePercentage = 40,
        )
        val selectionResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 40,
        )

        assertThat(selectionResponse.productPriceSyncPreviews).hasSize(1)
        with(selectionResponse.productPriceSyncPreviews.single()) {
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(
                baseResponse.productPriceSyncPreviews.single().updatedRetailPrice?.amountCents,
            )
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(
                baseResponse.productPriceSyncPreviews.single().updatedWholesalePrice?.amountCents,
            )
        }
    }

    @Test
    fun `SOT_ONLY with retail as SOT updates retail price and leaves wholesale at current Faire price`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // retailPricePercentage=100 means retail is the SOT (100% of Shopify price)
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00",
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            // SOT (retail): gets updated price computed via preserve-margin logic
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
            // Non-SOT (wholesale): stays at current Faire price
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1000L)
            // Previous prices are unchanged
            assertThat(previousRetailPrice?.amountCents).isEqualTo(2000L)
            assertThat(previousWholesalePrice?.amountCents).isEqualTo(1000L)
        }
    }

    @Test
    fun `SOT_ONLY with wholesale as SOT updates wholesale price and leaves retail at current Faire price`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // wholesalePricePercentage=100 means wholesale is the SOT (100% of Shopify price)
        // Set retail to 6000 so that new ratio (6000/3000=2.0) stays within bounds (1.25-10.0)
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 6000L,
            shopifyPrice = "30.00",
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            wholesalePricePercentage = 100,
            retailPricePercentage = 250,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            assertThat(isLinked).isTrue()
            // SOT (wholesale): gets updated price computed via preserve-margin logic
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(3000L)
            // Non-SOT (retail): stays at current Faire price because margin is within bounds
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(6000L)
            // Previous prices are unchanged
            assertThat(previousWholesalePrice?.amountCents).isEqualTo(1000L)
            assertThat(previousRetailPrice?.amountCents).isEqualTo(6000L)
        }
    }

    @Test
    fun `SOT_ONLY with retail as SOT preserves wholesale when margin is within bounds`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // Set up with existing margin of 2x (retail 2000 / wholesale 1000 = 2.0)
        // This is within default bounds (1.25 to 10.0)
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00", // New retail will be 3000
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            // SOT (retail) gets updated
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
            // Non-SOT (wholesale) is preserved because new ratio (3000/1000=3.0) is within bounds
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1000L)
        }
    }

    @Test
    fun `SOT_ONLY with retail as SOT falls back to computed wholesale when margin below min bound`() {
        // Set min ratio to 2.0 so that ratio of 1.5 is below bounds
        settingsMutator.writeSingleValue(ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO, 2.0)

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // Existing wholesale 2000, new retail will be 3000 → ratio 1.5 (below min of 2.0)
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 2000L,
            retailPriceCents = 4000L,
            shopifyPrice = "30.00", // New retail will be 3000
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            // SOT (retail) gets updated
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
            // Non-SOT (wholesale) falls back to computed price because 3000/2000=1.5 is below min of 2.0
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1500L)
        }
    }

    @Test
    fun `SOT_ONLY with retail as SOT falls back to computed wholesale when margin above max bound`() {
        // Set max ratio to 2.5 so that ratio of 3.0 is above bounds
        settingsMutator.writeSingleValue(ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO, 2.5)

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // Existing wholesale 1000, new retail will be 3000 → ratio 3.0 (above max of 2.5)
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00", // New retail will be 3000
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            retailPricePercentage = 100,
            wholesalePricePercentage = 50,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            // SOT (retail) gets updated
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
            // Non-SOT (wholesale) falls back to computed price because 3000/1000=3.0 is above max of 2.5
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1500L)
        }
    }

    @Test
    fun `SOT_ONLY with wholesale as SOT falls back to computed retail when margin below min bound`() {
        // Set min ratio to 3.0 so that ratio of 2.5 is below bounds
        settingsMutator.writeSingleValue(ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO, 3.0)

        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        // Existing wholesale=500, retail=2500 → existing margin ratio = 5.0
        // With preserve margin, computed prices will preserve this ratio:
        //   new wholesale = 1000 (from Shopify price 10.00 * 100%)
        //   computed retail = 1000 * 5.0 = 5000 (preserving margin)
        // Existing retail 2500 with new wholesale 1000 → ratio 2.5 (below min of 3.0)
        // So retail falls back to computed retail = 5000
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 500L,
            retailPriceCents = 2500L,
            shopifyPrice = "10.00",
        )

        val response = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
            priceSyncPreferenceSelection = PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING,
            wholesalePricePercentage = 100,
            retailPricePercentage = 250,
        )

        assertThat(response.productPriceSyncPreviews).hasSize(1)
        with(response.productPriceSyncPreviews.single()) {
            // SOT (wholesale) gets updated
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1000L)
            // Non-SOT (retail) falls back to computed price (with preserved margin) because
            // existing retail 2500 / new wholesale 1000 = 2.5 is below min ratio of 3.0
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(5000L)
        }
    }

    @Test
    fun `preview shows diff before price sync enabled then no diff after sync completes`() {
        priceSyncTestUtils.setupShopifyClient(currency = "USD", location = "USA")
        priceSyncTestUtils.createAndSyncProducts(
            brandsPosTester = brandsPosTester,
            wholesalePriceCents = 1000L,
            retailPriceCents = 2000L,
            shopifyPrice = "30.00",
        )

        // With pushPrices=false, preview shows a pending diff
        val preSyncResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(preSyncResponse.productPriceSyncPreviews).hasSize(1)
        with(preSyncResponse.productPriceSyncPreviews.single()) {
            assertThat(previousWholesalePrice?.amountCents).isEqualTo(1000L)
            assertThat(previousRetailPrice?.amountCents).isEqualTo(2000L)
            assertThat(updatedWholesalePrice?.amountCents).isEqualTo(1500L)
            assertThat(updatedRetailPrice?.amountCents).isEqualTo(3000L)
        }

        // Enable price sync with repush — price push job fires and syncs Faire prices
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = true),
                repushAllPrices = true,
            ),
        )

        // After sync, preview shows no diff — previous and updated prices match
        val postSyncResponse = brandsPosTester.getAllProductOptionPriceSyncPreview(
            linkedStatus = GetAllProductOptionPriceSyncPreviewRequest.LinkedStatusFilter.LINKED_ONLY,
        )

        assertThat(postSyncResponse.productPriceSyncPreviews).hasSize(1)
        with(postSyncResponse.productPriceSyncPreviews.single()) {
            assertThat(previousWholesalePrice?.amountCents).isEqualTo(updatedWholesalePrice?.amountCents)
            assertThat(previousRetailPrice?.amountCents).isEqualTo(updatedRetailPrice?.amountCents)
        }
    }

    private fun setupBrandTester(
        currency: JodaCurrencyUnit,
        unlinkExisting: Boolean = false,
    ) {
        if (unlinkExisting) {
            brandsPosTester.unlinkPos()
        }

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .faireBrandCurrency(currency)
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = false),
            ),
        )
    }

    private fun createFaireProduct(
        name: String? = null,
        unitMultiplier: Long = 1L,
    ): Product {
        val builder = productBuilderProvider.get()
            .setUnitMultiplier(unitMultiplier)
        if (name != null) {
            builder.setName(name)
        }
        return builder
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            )
            .build(brandsPosTester.brandToken)
    }
}
