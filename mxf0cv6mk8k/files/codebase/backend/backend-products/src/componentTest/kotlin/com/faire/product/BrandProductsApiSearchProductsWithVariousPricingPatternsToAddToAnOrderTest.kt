package com.faire.product

import com.faire.address.Country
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
import com.faire.common.TokenType.BRAND_ORDER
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
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedUserSessionDefaultsModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.brand_orders.BrandOrderConversionRateDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.orders.brand_orders.DbBrandOrder
import com.faire.orders.currency_conversion.BrandOrderMoneyChanger
import com.faire.orders.currency_conversion.NoOpBrandOrderCurrencyConversionRateDataLoader
import com.faire.orders.currency_conversion.RealBrandOrderMoneyChanger
import com.faire.payments.OrderLevelPayoutCostCalculator
import com.faire.payments.PayoutCostCalculator
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsResponse.ProductDetail
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.RetailerSeed
import com.faire.users.retailerToken
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val ONLY_EUR_PRODUCT = "Only EUR Product"
private const val EUR_AND_USD_PRODUCT = "EUR and USD Product"
private const val ONLY_USD_PRODUCT = "Only USD Product"
private const val UNPRICED_DRAFT_PRODUCT = "Unpriced Draft Product"
private const val MIXED_PRICING_PRODUCT = "Mixed Pricing Product"

@TagProductArea(ProductArea.PRODUCTS)
internal class BrandProductsApiSearchProductsWithVariousPricingPatternsToAddToAnOrderTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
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
                    requestStaticInjection(DbBrandOrder::class.java)
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<BrandPreviewLocales>().to<RealBrandPreviewLocales>()
                    bind<ProductOptionPriceProvider>().asEagerSingleton()
                }
            },
        )
        .withClassUnderTest(EligibleBrandProductSearcher::class)
        .withAdditionalDependencies(
            BrandDbSeeder::class,
            RetailerDbSeeder::class,
            BrandOrderDbSeeder::class,
            BrandOrderConversionRateDbSeeder::class,
        )
        .build()

    @Inject
    private lateinit var searcher: EligibleBrandProductSearcher

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    @Inject
    private lateinit var brandOrderConversionRateDbSeeder: BrandOrderConversionRateDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandCatalogCurrencyProvider: FakeBrandCatalogCurrencyProvider

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setup() {
        conversionRateRetriever.configureRate(USD, EUR, 0.5)
        brandToken = brandDbSeeder.seed(shopCurrency = EUR, basedIn = Country.FRA)
        brandCatalogCurrencyProvider.setCurrency(brandToken, EUR)

        seedProduct(ONLY_EUR_PRODUCT, listOf(buildEuropePrice(wholesalePriceMinor = 10_00)))
        seedProduct(
            EUR_AND_USD_PRODUCT,
            listOf(
                buildEuropePrice(wholesalePriceMinor = 10_00),
                buildUsaPrice(wholesalePriceMinor = 10_00),
            ),
        )
        seedProduct(ONLY_USD_PRODUCT, listOf(buildUsaPrice(wholesalePriceMinor = 10_00)))
    }

    @Test
    fun `show specific price for edited brand order when brand currency is enabled for orders`() {
        val wholesalePrice = searchWholesalePrice(
            query = "EUR and USD",
            retailerCountry = Country.USA,
        )

        assertThat(wholesalePrice).isEqualToEUR(5_00L)
    }

    @Test
    fun `show specific price for edited brand order`() {
        val wholesalePrice = searchWholesalePrice(
            query = "EUR and USD",
            retailerCountry = Country.USA,
        )

        assertThat(wholesalePrice).isEqualTo(
            moneyOf(5_00L, EUR).copy(
                originalAmountCents = 10_00L,
                originalCurrency = USD.code,
            ),
        )
    }

    @Test
    fun `can fetch EUR price and convert it to USD for American retailer`() {
        val wholesalePrice = searchWholesalePrice(
            query = "Only EUR Product",
            retailerCountry = Country.USA,
        )

        assertThat(wholesalePrice).isEqualToEUR(10_00)
    }

    @Test
    fun `can fetch EUR price for European retailer`() {
        val wholesalePrice = searchWholesalePrice(
            query = "Only EUR Product",
            retailerCountry = Country.FRA,
        )

        assertThat(wholesalePrice).isEqualToEUR(10_00)
    }

    @Test
    fun `can fetch EUR price for European retailer for product with both EUR and USD prices`() {
        val wholesalePrice = searchWholesalePrice(
            query = "EUR and USD",
            retailerCountry = Country.FRA,
        )

        assertThat(wholesalePrice).isEqualToEUR(10_00)
    }

    @Test
    fun `can fetch USD price for American retailer for product with both EUR and USD prices`() {
        val wholesalePrice = searchWholesalePrice(
            query = "EUR and USD",
            retailerCountry = Country.USA,
        )

        assertThat(wholesalePrice).isEqualToEUR(5_00)
    }

    @Test
    fun `can fetch USD price for European retailer for product with only USD price`() {
        val wholesalePrice = searchWholesalePrice(
            query = "Only USD",
            retailerCountry = Country.FRA,
        )

        assertThat(wholesalePrice).isEqualToEUR(5_00)
    }

    @Test
    fun `can fetch USD price for American retailer for product with only USD price`() {
        val wholesalePrice = searchWholesalePrice(
            query = "Only USD",
            retailerCountry = Country.USA,
        )

        assertThat(wholesalePrice).isEqualToEUR(5_00)
    }

    @Test
    fun `excludes not for sale product whose only option has no prices`() {
        seedProduct(
            name = UNPRICED_DRAFT_PRODUCT,
            prices = listOf(),
            lifecycleState = DRAFT,
            saleState = NOT_FOR_SALE,
        )

        val results = search(query = UNPRICED_DRAFT_PRODUCT, retailerCountry = Country.USA)

        assertThat(results).isEmpty()
    }

    @Test
    fun `keeps priced options and excludes unpriced options of the same product`() {
        val productToken = seedProduct(MIXED_PRICING_PRODUCT, listOf(buildUsaPrice(wholesalePriceMinor = 10_00)))
        serviceEventFixture.createProductOption(
            productToken = productToken,
            brandToken = brandToken,
            prices = listOf(),
            saleState = NOT_FOR_SALE,
        )

        val results = search(query = MIXED_PRICING_PRODUCT, retailerCountry = Country.USA)

        assertThat(results.single().optionDetails.single().wholesalePrice).isEqualToEUR(5_00)
    }

    private fun seedProduct(
        name: String,
        prices: List<ProductOption.Price>,
        lifecycleState: LifecycleState = PUBLISHED,
        saleState: State = FOR_SALE,
    ): Token<PRODUCT> {
        val product = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = name,
            lifecycleState = lifecycleState,
            saleState = saleState,
        )
        serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            prices = prices,
            saleState = saleState,
        )
        return product.token
    }

    private fun searchWholesalePrice(query: String, retailerCountry: Country): FaireMoney {
        return search(query, retailerCountry).single().optionDetails.single().wholesalePrice!!
    }

    private fun search(query: String, retailerCountry: Country): List<ProductDetail> {
        val brandOrderToken = seedEditedBrandOrder(retailerCountry)
        return searcher.searchEligibleProductsForAddingToAnEditedOrder(
            brandToken = brandToken,
            query = query,
            preorderFilter = PreorderFilter.ALL,
            shippingWindow = null,
            pageNumber = 1L,
            pageSize = 15L,
            editedBrandOrderToken = brandOrderToken,
        ).results
    }

    private fun seedEditedBrandOrder(retailerCountry: Country): Token<BRAND_ORDER> {
        val retailer = retailerDbSeeder.seed(RetailerSeed(country = retailerCountry))
        val seededBrandOrder = brandOrderDbSeeder.seed(
            retailerToken = retailer.retailerToken(),
            brandToken = brandToken,
            params = BrandOrderSeed(brandCurrency = EUR),
        )
        brandOrderConversionRateDbSeeder.seed(
            brandOrderToken = seededBrandOrder.brandOrderToken,
            event = BrandOrder.ConversionRate.Event.CREATED,
            rate = CurrencyConversionRate(
                fromCurrency = USD.code,
                toCurrency = EUR.code,
                rate = 0.5,
            ),
        )
        return seededBrandOrder.brandOrderToken
    }
}
