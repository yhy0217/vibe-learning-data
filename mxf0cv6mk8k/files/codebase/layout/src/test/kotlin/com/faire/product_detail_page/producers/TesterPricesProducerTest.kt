package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.MoneyChanger
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.geo.PriceGeoConstraint
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val SESSION_BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

private val USA_TESTER_PRICE = moneyOf(10_00L, CurrencyUnit.USD)
private val GBR_TESTER_PRICE = moneyOf(8_00L, CurrencyUnit.GBP)
private val EUR_TESTER_PRICE = moneyOf(9_00L, CurrencyUnit.EUR)
private val PROMO_PRICE = ItemPromoPrice(discountBps = 50_00L)
private val OPTION_PROMO_PRICE = ItemPromoPrice(discountBps = 40_00L)

private val TESTER_PRICED_PRODUCT = Product(
    token = PRODUCT_TOKEN.id,
    brandToken = BRAND_TOKEN.id,
    testerPrice = USA_TESTER_PRICE,
    testerPrices = listOf(
        ProductTesterPrice(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            testerPrice = USA_TESTER_PRICE,
        ),
        ProductTesterPrice(
            geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
            testerPrice = GBR_TESTER_PRICE,
        ),
    ),
)

private val TESTER_PRICES_BY_GEO = PricesMap(
    brandToken = BRAND_TOKEN,
    prices = mapOf(
        PriceGeoConstraint(country = Country.USA.iso3166alpha3) to USA_TESTER_PRICE,
        PriceGeoConstraint(country = Country.GBR.iso3166alpha3) to GBR_TESTER_PRICE,
    ),
)

private val USA_OPTION_PRICE = ProductOption.Price(
    wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
    retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
)

private val TESTER_OPTION = ProductOption(
    token = OPTION_TOKEN.id,
    brandToken = BRAND_TOKEN.id,
    productToken = PRODUCT_TOKEN.id,
    testerPrice = USA_TESTER_PRICE,
    testerPriceCents = USA_TESTER_PRICE.amountCents,
    prices = listOf(USA_OPTION_PRICE),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class TesterPricesProducerTest {
    private val brandCatalogCurrencyProvider = mockk<BrandCatalogCurrencyProvider>()
    private val brandPreviewInformationProvider = mockk<BrandPreviewInformationProvider>()
    private val brandProductPromoPriceCalculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>()
    private val geoSpecificPriceRetriever = mockk<GeoSpecificPriceRetriever>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val productOptionPriceProvider = mockk<ProductOptionPriceProvider>()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val calculator = mockk<BrandProductPromoPriceCalculator>()

    private val producer = TesterPricesProducer(
        brandProductPromoPriceCalculatorFactory = brandProductPromoPriceCalculatorFactory,
        geoPriceSwapResolver = GeoPriceSwapResolver(brandCatalogCurrencyProvider, brandPreviewInformationProvider),
        geoSpecificPriceRetriever = geoSpecificPriceRetriever,
        moneyChanger = moneyChanger,
        productOptionPriceProvider = productOptionPriceProvider,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    @BeforeEach
    fun setUp() {
        every { calculator.isEmpty() } returns false
        every { brandPreviewInformationProvider.shouldUseBrandPreviewPrices() } returns false
    }

    @Test
    fun `serves the retailer's geo tester price converted into the retailer's currency, and its promo price`() {
        stubSessionCurrency(CurrencyUnit.EUR)
        stubGeoTesterPrice(GBR_TESTER_PRICE)
        every { moneyChanger.convert(GBR_TESTER_PRICE, CurrencyUnit.EUR) } returns EUR_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = EUR_TESTER_PRICE, targetCurrency = CurrencyUnit.EUR)

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        with(result) {
            assertThat(testerPrice).isEqualTo(EUR_TESTER_PRICE)
            assertThat(testerPromoPrice).isEqualTo(PROMO_PRICE)
        }
    }

    @Test
    fun `hides the tester when the product has no tester price for the retailer's geo`() {
        stubSessionCurrency(CurrencyUnit.EUR)
        stubGeoTesterPrice(null)
        stubTesterPromoPrice(testerPrice = null, targetCurrency = CurrencyUnit.EUR, promoPrice = null)

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        with(result) {
            assertThat(testerPrice).isNull()
            assertThat(testerPromoPrice).isNull()
        }
    }

    @Test
    fun `resolves the geo tester price even when the product's own tester price was removed`() {
        stubSessionCurrency(CurrencyUnit.USD)
        stubGeoTesterPrice(USA_TESTER_PRICE)
        every { moneyChanger.convert(USA_TESTER_PRICE, CurrencyUnit.USD) } returns USA_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = USA_TESTER_PRICE, targetCurrency = CurrencyUnit.USD)

        val result = produce(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            product = TESTER_PRICED_PRODUCT.copy(testerPrice = null, testerPriceCents = null),
        )

        assertThat(result.testerPrice).isEqualTo(USA_TESTER_PRICE)
    }

    @Test
    fun `keeps the tester price but no promo price when no promo applies`() {
        every { calculator.isEmpty() } returns true
        stubSessionCurrency(CurrencyUnit.EUR)
        stubGeoTesterPrice(GBR_TESTER_PRICE)
        every { moneyChanger.convert(GBR_TESTER_PRICE, CurrencyUnit.EUR) } returns EUR_TESTER_PRICE

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        with(result) {
            assertThat(testerPrice).isEqualTo(EUR_TESTER_PRICE)
            assertThat(testerPromoPrice).isNull()
        }
    }

    @Test
    fun `fetches promos without a retailer when the shared calculator skipped the logged-out session`() {
        every {
            brandProductPromoPriceCalculatorFactory.createForProducts(
                products = setOf(productData(testerPrice = null)),
                retailerToken = null,
            )
        } returns calculator
        stubSessionCurrency(CurrencyUnit.USD)
        stubGeoTesterPrice(USA_TESTER_PRICE)
        every { moneyChanger.convert(USA_TESTER_PRICE, CurrencyUnit.USD) } returns USA_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = USA_TESTER_PRICE, targetCurrency = CurrencyUnit.USD)

        val result = produce(FakeLoggedOutSessionData, sharedCalculator = null)

        assertThat(result.testerPromoPrice).isEqualTo(PROMO_PRICE)
    }

    @Test
    fun `converts a USD brand's own tester price and leaves the promo price unconverted`() {
        val cadTesterPrice = moneyOf(14_00L, CurrencyUnit.CAD)
        every { brandCatalogCurrencyProvider.get(SESSION_BRAND_TOKEN) } returns CurrencyUnit.USD
        stubSessionCurrency(CurrencyUnit.CAD)
        every { moneyChanger.convert(USA_TESTER_PRICE, CurrencyUnit.CAD) } returns cadTesterPrice
        stubTesterPromoPrice(testerPrice = cadTesterPrice, targetCurrency = null)

        val result = produce(
            sessionData = FakeBrandSessionData(SESSION_BRAND_TOKEN),
            product = TESTER_PRICED_PRODUCT.copy(testerPrice = null, testerPriceCents = 10_00L),
        )

        with(result) {
            assertThat(testerPrice).isEqualTo(cadTesterPrice)
            assertThat(testerPromoPrice).isEqualTo(PROMO_PRICE)
        }
    }

    @Test
    fun `resolves the geo tester price for a brand whose shop currency is not USD`() {
        every { brandCatalogCurrencyProvider.get(SESSION_BRAND_TOKEN) } returns CurrencyUnit.GBP
        stubSessionCurrency(CurrencyUnit.GBP)
        stubGeoTesterPrice(GBR_TESTER_PRICE)
        every { moneyChanger.convert(GBR_TESTER_PRICE, CurrencyUnit.GBP) } returns GBR_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = GBR_TESTER_PRICE, targetCurrency = null)

        val result = produce(FakeBrandSessionData(SESSION_BRAND_TOKEN))

        assertThat(result.testerPrice).isEqualTo(GBR_TESTER_PRICE)
    }

    @Test
    fun `resolves the geo tester price for a brand previewing as a retailer`() {
        every { brandPreviewInformationProvider.shouldUseBrandPreviewPrices() } returns true
        stubSessionCurrency(CurrencyUnit.GBP)
        stubGeoTesterPrice(GBR_TESTER_PRICE)
        every { moneyChanger.convert(GBR_TESTER_PRICE, CurrencyUnit.GBP) } returns GBR_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = GBR_TESTER_PRICE, targetCurrency = null)

        val result = produce(FakeBrandSessionData(SESSION_BRAND_TOKEN))

        assertThat(result.testerPrice).isEqualTo(GBR_TESTER_PRICE)
    }

    @Test
    fun `converts an option's own tester price into the retailer's currency and discounts it`() {
        stubRetailerInEurWithGbrTester()
        every { productOptionPriceProvider.get(TESTER_OPTION, null, null) } returns USA_OPTION_PRICE
        val eurOptionTesterPrice = moneyOf(9_20L, CurrencyUnit.EUR)
        every { moneyChanger.convert(USA_TESTER_PRICE, CurrencyUnit.EUR) } returns eurOptionTesterPrice
        stubOptionTesterPromoPrice(optionTesterPrice = eurOptionTesterPrice, targetCurrency = CurrencyUnit.EUR)

        val result = produce(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            product = TESTER_PRICED_PRODUCT.copy(options = listOf(TESTER_OPTION)),
        )

        assertThat(result.options).containsExactlyEntriesOf(
            mapOf(
                OPTION_TOKEN to TesterPricesProducer.OptionTesterPrices(
                    testerPrice = eurOptionTesterPrice,
                    testerPriceCents = 9_20L,
                    testerPromoPrice = OPTION_PROMO_PRICE,
                ),
            ),
        )
    }

    @Test
    fun `leaves an option's tester price unconverted when the option has no price to convert by`() {
        stubRetailerInEurWithGbrTester()
        val unpricedOption = TESTER_OPTION.copy(prices = listOf())
        every { productOptionPriceProvider.get(unpricedOption, null, null) } returns null
        stubOptionTesterPromoPrice(optionTesterPrice = USA_TESTER_PRICE, targetCurrency = CurrencyUnit.EUR)

        val result = produce(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            product = TESTER_PRICED_PRODUCT.copy(options = listOf(unpricedOption)),
        )

        assertThat(result.options.getValue(OPTION_TOKEN)).isEqualTo(
            TesterPricesProducer.OptionTesterPrices(
                testerPrice = USA_TESTER_PRICE,
                testerPriceCents = 10_00L,
                testerPromoPrice = OPTION_PROMO_PRICE,
            ),
        )
    }

    @Test
    fun `gives an option without testers no tester values`() {
        stubRetailerInEurWithGbrTester()
        val optionWithoutTesters = TESTER_OPTION.copy(testerPrice = null, testerPriceCents = null)

        val result = produce(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            product = TESTER_PRICED_PRODUCT.copy(options = listOf(optionWithoutTesters)),
        )

        assertThat(result.options.getValue(OPTION_TOKEN)).isEqualTo(
            TesterPricesProducer.OptionTesterPrices(testerPrice = null, testerPriceCents = null, testerPromoPrice = null),
        )
    }

    private fun stubRetailerInEurWithGbrTester() {
        stubSessionCurrency(CurrencyUnit.EUR)
        stubGeoTesterPrice(GBR_TESTER_PRICE)
        every { moneyChanger.convert(GBR_TESTER_PRICE, CurrencyUnit.EUR) } returns EUR_TESTER_PRICE
        stubTesterPromoPrice(testerPrice = EUR_TESTER_PRICE, targetCurrency = CurrencyUnit.EUR)
    }

    private fun stubSessionCurrency(currency: CurrencyUnit) {
        every { userSessionCurrencyProvider.get() } returns currency
    }

    private fun stubGeoTesterPrice(price: FaireMoney?) {
        every { geoSpecificPriceRetriever.get(TESTER_PRICES_BY_GEO, null, null) } returns price
    }

    private fun stubTesterPromoPrice(
        testerPrice: FaireMoney?,
        targetCurrency: CurrencyUnit?,
        promoPrice: ItemPromoPrice? = PROMO_PRICE,
    ) {
        every {
            calculator.calculateTesterPromoPrice(
                product = productData(testerPrice = testerPrice),
                targetCurrency = targetCurrency,
            )
        } returns promoPrice
    }

    private fun stubOptionTesterPromoPrice(optionTesterPrice: FaireMoney, targetCurrency: CurrencyUnit) {
        every {
            calculator.calculateProductOptionPromoPrice(
                product = productData(testerPrice = EUR_TESTER_PRICE),
                price = optionTesterPrice,
                targetCurrency = targetCurrency,
                quantity = 1L,
            )
        } returns OPTION_PROMO_PRICE
    }

    private fun produce(
        sessionData: SessionData,
        product: Product = TESTER_PRICED_PRODUCT,
        sharedCalculator: BrandProductPromoPriceCalculator? = calculator,
    ): TesterPricesProducer.TesterPrices = producer.produces(product, sessionData, sharedCalculator)

    private fun productData(testerPrice: FaireMoney?): ProductData =
        ProductData(brandToken = BRAND_TOKEN, productToken = PRODUCT_TOKEN, testerPrice = testerPrice)
}
