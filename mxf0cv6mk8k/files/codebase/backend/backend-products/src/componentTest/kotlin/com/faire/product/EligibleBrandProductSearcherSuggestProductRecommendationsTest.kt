package com.faire.product

import com.faire.address.GeoConstraints
import com.faire.brand.BrandDbSeeder
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.catalog.FakeBrandCatalogCurrencyProvider
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DatabaseBackedTestWireCache
import com.faire.core.cache.WireCache
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.BrandPreviewLocales
import com.faire.core.localization.RealBrandPreviewLocales
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.TestActionScopedUserSessionDefaultsModule
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.currency_conversion.BrandOrderMoneyChanger
import com.faire.orders.currency_conversion.NoOpBrandOrderCurrencyConversionRateDataLoader
import com.faire.orders.currency_conversion.RealBrandOrderMoneyChanger
import com.faire.payments.OrderLevelPayoutCostCalculator
import com.faire.payments.PayoutCostCalculator
import com.faire.products.ProductDetailConverter
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class EligibleBrandProductSearcherSuggestProductRecommendationsTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(TestMoneyChangerModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(NoopEventPublisherModule)
        .addModules(TestActionScopedUserSessionDefaultsModule())
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
                    bind<WireCache>().to<DatabaseBackedTestWireCache>()
                    bind<BrandCatalogCurrencyProvider>().to<FakeBrandCatalogCurrencyProvider>()
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<BrandOrderMoneyChanger>().to<RealBrandOrderMoneyChanger>()
                    bind<BrandOrderMoneyChanger.CurrencyConversionRateDataLoader>()
                        .toInstance(NoOpBrandOrderCurrencyConversionRateDataLoader)
                    bind<PayoutCostCalculator>().to<OrderLevelPayoutCostCalculator>()
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<BrandPreviewLocales>().to<RealBrandPreviewLocales>()
                    bind<ProductOptionPriceProvider>().asEagerSingleton()
                    bind<ProductDetailConverter>().asEagerSingleton()
                }
            },
        )
        .withClassUnderTest(EligibleBrandProductSearcher::class)
        .withAdditionalDependencies(
            BrandDbSeeder::class,
            ProductCustomizationDbSeeder::class,
        )
        .build()

    @Inject
    private lateinit var searcher: EligibleBrandProductSearcher

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var productCustomizationDbSeeder: ProductCustomizationDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandCatalogCurrencyProvider: FakeBrandCatalogCurrencyProvider

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setup() {
        brandToken = brandDbSeeder.seed()
    }

    @Test
    fun `no duplicates are returned and when brand has less than 3 products, we prioritize newProduct section`() {
        val productToken = seedPublishedForSaleProduct()

        with(suggestProductRecommendations()) {
            assertThat(newProducts.single().productToken).isEqualTo(productToken.id)
            assertThat(bestSellers).isEmpty()
        }
    }

    @Test
    fun `soft deleted products are not suggested`() {
        val regularProductToken = seedPublishedForSaleProduct()
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            saleState = Product.State.NOT_FOR_SALE,
        )

        with(suggestProductRecommendations()) {
            assertThat(bestSellers).isEmpty()
            assertThat(newProducts.single().productToken).isEqualTo(regularProductToken.id)
        }
    }

    @Test
    fun `customizable products are not suggested`() {
        val regularProductToken = seedPublishedForSaleProduct()
        val customizedProductToken = seedPublishedForSaleProduct()
        productCustomizationDbSeeder.seed(customizedProductToken)

        with(suggestProductRecommendations()) {
            assertThat(bestSellers).isEmpty()
            assertThat(newProducts.single().productToken).isEqualTo(regularProductToken.id)
        }
    }

    @Test
    fun `open-sizing products are not suggested`() {
        val regularProductToken = seedPublishedForSaleProduct()
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
            perStyleMinOrderQuantity = Quantity(12L),
        )

        with(suggestProductRecommendations()) {
            assertThat(bestSellers).isEmpty()
            assertThat(newProducts.single().productToken).isEqualTo(regularProductToken.id)
        }
    }

    @Test
    fun `products are not returned in newProduct section if it's active for more than 6 months`() {
        clock.setNow(DateTime(2021, 1, 1, 0, 0, 0, 0))
        val productToken = seedPublishedForSaleProduct()

        clock.setNow(DateTime(2021, 7, 2, 0, 0, 0, 0))
        with(suggestProductRecommendations()) {
            assertThat(newProducts).isEmpty()
            assertThat(bestSellers.single().productToken).isEqualTo(productToken.id)
        }
    }

    @Test
    fun `spaces are given to best sellers if not enough new products`() {
        clock.setNow(DateTime(2021, 1, 1, 0, 0, 0, 0))
        val oldProductTokens = (1 until EligibleBrandProductSearcher.MAX_RECOMMENDATIONS).map {
            seedPublishedForSaleProduct(score = it.toLong())
        }

        clock.setNow(DateTime(2021, 7, 2, 0, 0, 0, 0))
        val newProductToken = seedPublishedForSaleProduct()

        with(suggestProductRecommendations()) {
            assertThat(newProducts.single().productToken).isEqualTo(newProductToken.id)
            assertThat(bestSellers.map { it.productToken }).containsExactlyElementsOf(oldProductTokens.map { it.id })
        }
    }

    @Test
    fun `product recommendations does not exceed max number of products`() {
        for (index in 1..(EligibleBrandProductSearcher.MAX_RECOMMENDATIONS + 1)) {
            seedPublishedForSaleProduct(name = "p$index", score = index.toLong())
            clock.advance(1, TimeUnit.MINUTES)
        }

        with(suggestProductRecommendations()) {
            // 3 most recently active products
            assertThat(newProducts.map { it.productName }).containsExactly("p7", "p6", "p5")
            // 3 products with highest ranking
            assertThat(bestSellers.map { it.productName }).containsExactly("p1", "p2", "p3")
        }
    }

    @Test
    fun `recommendation contains correct product type when preorder filter is specified`() {
        clock.setNow(DateTime(2021, 1, 1, 0, 0, 0, 0))
        val p1 = seedPublishedForSaleProduct(score = 10)
        val p2 = seedPublishedForSaleProduct(score = 20)
        val p3 = seedPublishedForSaleProduct(isPreorderable = true)

        clock.setNow(DateTime(2021, 7, 2, 0, 0, 0, 0))
        val p4 = seedPublishedForSaleProduct()
        clock.advance(duration = 10L, timeUnit = TimeUnit.MINUTES)
        val p5 = seedPublishedForSaleProduct()
        val p6 = seedPublishedForSaleProduct(isPreorderable = true)

        val response1 = suggestProductRecommendations()
        assertThat(response1.newProducts).hasSize(3)
        assertThat(response1.bestSellers).hasSize(3)

        val response2 = suggestProductRecommendations(preorderFilter = PreorderFilter.EXCEPT)
        assertThat(response2.newProducts.map { it.productToken }).containsExactly(p5.id, p4.id)
        assertThat(response2.bestSellers.map { it.productToken }).containsExactly(p1.id, p2.id)

        val response3 = suggestProductRecommendations(preorderFilter = PreorderFilter.ONLY)
        assertThat(response3.newProducts.single().productToken).isEqualTo(p6.id)
        assertThat(response3.bestSellers.single().productToken).isEqualTo(p3.id)
    }

    @Test
    fun `when shipping windows specified, only return preorder products that match exactly`() {
        val matchingShipDate = DateTime(2021, 8, 1, 0, 0, 0, 0)
        val matchingShipWindowDays = 2

        clock.setNow(DateTime(2021, 1, 1, 0, 0, 0, 0))
        val p1 = seedPublishedForSaleProduct(
            isPreorderable = true,
            expectedShipDate = matchingShipDate,
            expectedShipWindowDays = matchingShipWindowDays,
        )
        val p2 = seedPublishedForSaleProduct(
            isPreorderable = true,
            expectedShipDate = matchingShipDate,
            expectedShipWindowDays = matchingShipWindowDays,
        )

        clock.setNow(DateTime(2021, 7, 2, 0, 0, 0, 0))
        val p3 = seedPublishedForSaleProduct(
            isPreorderable = true,
            expectedShipDate = matchingShipDate,
            expectedShipWindowDays = matchingShipWindowDays,
        )

        // advance the clock because new products are sorted by when they're first available
        clock.advance(duration = 10L, timeUnit = TimeUnit.MINUTES)

        val p4 = seedPublishedForSaleProduct(
            isPreorderable = true,
            expectedShipDate = matchingShipDate,
            expectedShipWindowDays = matchingShipWindowDays,
        )

        seedPublishedForSaleProduct(
            isPreorderable = true,
            expectedShipDate = matchingShipDate,
            expectedShipWindowDays = 10,
        )

        seedPublishedForSaleProduct()

        val response = suggestProductRecommendations(
            preorderFilter = PreorderFilter.ONLY,
            preorderShippingWindow = ShippingWindow(start = matchingShipDate, durationDays = matchingShipWindowDays),
        )

        assertThat(response.newProducts.map { it.productToken }).containsExactly(p4.id, p3.id)
        assertThat(response.bestSellers.map { it.productToken }).containsExactly(p1.id, p2.id)
    }

    @Test
    fun `only published for sale products are returned in recommendations`() {
        clock.setNow(DateTime(2021, 1, 1, 0, 0, 0, 0))
        val p1 = seedPublishedForSaleProduct()

        clock.setNow(DateTime(2021, 7, 2, 0, 0, 0, 0))
        val p2 = seedPublishedForSaleProduct()

        // unpublished product
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            saleState = Product.State.NOT_FOR_SALE,
        )

        // sales paused product
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.SALES_PAUSED,
            backorderedUntilDate = clock.currentDateTime().plusDays(3).withTimeAtStartOfDay(),
        )

        val response = suggestProductRecommendations(preorderFilter = PreorderFilter.ALL)
        assertThat(response.newProducts.map { it.productToken }).containsExactly(p2.id)
        assertThat(response.bestSellers.map { it.productToken }).containsExactly(p1.id)
    }

    @Test
    fun `handles products with only GBR prices when brand shop currency is AUD`() {
        brandCatalogCurrencyProvider.setCurrency(brandToken, CurrencyUnit.of("AUD"))

        // Create a product with only GBR prices (no USA, no AUS)
        // This simulates the real-world scenario where a brand has AUD shop currency
        // but their products are priced in GBP only
        val gbrPrice = ProductOption.Price(
            wholesalePrice = moneyOf(10_00L, CurrencyUnit.of("GBP")),
            retailPrice = moneyOf(20_00L, CurrencyUnit.of("GBP")),
            geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
        )

        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            prices = listOf(gbrPrice),
        )

        // The endpoint should not throw an NPE even though there's no USA or AUS price
        // to fall back to when shop currency is AUD
        val response = suggestProductRecommendations(preorderFilter = PreorderFilter.ALL)

        // Verify the product appears in results
        assertThat(response.newProducts).hasSize(1)
        val productDetail = response.newProducts.first()
        assertThat(productDetail.productToken).isEqualTo(productToken.id)

        // The single wholesalePrice field should be null (no matching geo)
        // but the prices array should still contain the GBR price
        assertThat(productDetail.optionDetails).hasSize(1)
        val optionDetail = productDetail.optionDetails.first()
        assertThat(optionDetail.wholesalePrice).isNull()
        assertThat(optionDetail.prices).hasSize(1)
        assertThat(optionDetail.prices.first().wholesalePrice?.currency).isEqualTo("GBP")
        assertThat(optionDetail.prices.first().wholesalePrice?.amountCents).isEqualTo(10_00L)
    }

    private fun seedPublishedForSaleProduct(
        name: String = "Product ${Token.generate<PRODUCT>()}",
        score: Long = 0L,
        isPreorderable: Boolean = false,
        expectedShipDate: DateTime? = null,
        expectedShipWindowDays: Int? = null,
    ) = serviceEventFixture.createProduct(
        brandToken = brandToken,
        name = name,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        saleState = Product.State.FOR_SALE,
        score = score,
        isPreorderable = isPreorderable,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
    ).token

    private fun suggestProductRecommendations(
        preorderFilter: PreorderFilter = PreorderFilter.ALL,
        preorderShippingWindow: ShippingWindow? = null,
    ) = searcher.getSuggestedRecommendations(
        brandToken = brandToken,
        excludeProductTokens = listOf(),
        preorderFilter = preorderFilter,
        shippingWindow = preorderShippingWindow,
    )
}
