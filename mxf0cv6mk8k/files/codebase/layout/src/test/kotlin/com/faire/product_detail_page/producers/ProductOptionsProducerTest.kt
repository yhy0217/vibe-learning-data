package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.test.assertInvariantViolationRecorded
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.FakeMoneyChanger
import com.faire.product.ProductOptionPriceProvider
import com.faire.product_detail_page.FakeEmployeeSessionData
import com.faire.product_detail_page.ProductOptionSessionPricer
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val PRODUCT_TOKEN = "p_1"
private const val OPTION_TOKEN = "po_1"
private const val STALE_BRAND_PROMO_TOKEN = "bp_stale"

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_DATA = ProductData(
    brandToken = BRAND_TOKEN,
    productToken = PRODUCT_TOKEN.toToken(),
    testerPrice = null,
)
private val PROMO_PRICE = ItemPromoPrice(discountBps = 25_00L)
private val USA_PROMO_PRICE = ItemPromoPrice(
    discountBps = 25_00L,
    discountedItemPrice = moneyOf(7_50L, CurrencyUnit.USD),
)
private val CAN_PROMO_PRICE = ItemPromoPrice(
    discountBps = 25_00L,
    discountedItemPrice = moneyOf(9_00L, CurrencyUnit.CAD),
)
private val RETAILER_SESSION = FakeRetailerSessionData(Token.generate<RETAILER>())

private val USA_PRICE = ProductOption.Price(
    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
)
private val CAN_PRICE = ProductOption.Price(
    geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
    wholesalePrice = moneyOf(12_00L, CurrencyUnit.CAD),
    retailPrice = moneyOf(24_00L, CurrencyUnit.CAD),
)
private val PRICED_OPTION = ProductOption(
    token = OPTION_TOKEN,
    productToken = PRODUCT_TOKEN,
    brandToken = BRAND_TOKEN.id,
    availableUnits = 1L,
    prices = listOf(USA_PRICE, CAN_PRICE),
)
private val STALE_PROMO_PRICE = ItemPromoPrice(
    brandPromoToken = STALE_BRAND_PROMO_TOKEN,
    discountBps = 10_00L,
)
private val OPTION_WITH_STALE_PROMO = PRICED_OPTION.copy(
    prices = listOf(USA_PRICE.copy(wholesalePromoPrice = STALE_PROMO_PRICE)),
)

private val NO_TESTER_PRICES = TesterPricesProducer.TesterPrices(
    testerPrice = null,
    testerPromoPrice = null,
    options = mapOf(),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductOptionsProducerTest {

    private val inventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher>()
    private val brandCatalogCurrencyProvider = mockk<BrandCatalogCurrencyProvider>()
    private val brandPreviewInformationProvider = mockk<BrandPreviewInformationProvider>()
    private val productOptionPriceProvider = mockk<ProductOptionPriceProvider>()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val moneyChanger = FakeMoneyChanger()
    private val calculator = mockk<BrandProductPromoPriceCalculator>()
    private val invariantFactory = mockk<Invariant.Factory> {
        every { create(any<Logger>()) } answers { Invariant.createStandalone(firstArg()) }
    }

    private val producer = ProductOptionsProducer(
        productOptionAvailableInventoryFetcher = inventoryFetcher,
        productOptionSessionPricer = ProductOptionSessionPricer(
            geoPriceSwapResolver = GeoPriceSwapResolver(brandCatalogCurrencyProvider, brandPreviewInformationProvider),
            moneyChanger = moneyChanger,
            productOptionPriceProvider = productOptionPriceProvider,
            invariantFactory = invariantFactory,
        ),
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    private val inventoryKey = OptionInventoryKey(
        productToken = PRODUCT_TOKEN.toToken(),
        optionToken = OPTION_TOKEN.toToken(),
    )

    @BeforeEach
    fun setUp() {
        every { brandPreviewInformationProvider.shouldUseBrandPreviewPrices() } returns false
        every { calculator.isEmpty() } returns true
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.USD
        stubGeoPrice(USA_PRICE)
        stubInventory(mapOf())
    }

    @Test
    fun `fills available units from the live inventory fetch when the option has none`() {
        stubInventory(mapOf(inventoryKey to InventoryQuantity.Quantity(7L)))

        val options = produce(productWith(option(availableUnits = null)))

        assertThat(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>()).availableUnits).isEqualTo(7L)
    }

    @Test
    fun `keeps the option's own available units rather than overwriting them from inventory`() {
        stubInventory(mapOf(inventoryKey to InventoryQuantity.Quantity(7L)))

        val options = produce(productWith(option(availableUnits = 3L)))

        assertThat(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>()).availableUnits).isEqualTo(3L)
    }

    @Test
    fun `leaves available units null when inventory has no entry for the option`() {
        val options = produce(productWith(option(availableUnits = null)))

        assertThat(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>()).availableUnits).isNull()
    }

    @Test
    fun `redacts tariff codes when asked`() {
        val optionWithTariffs = option(availableUnits = 1L).copy(
            tariffCode = "1234.56",
            predictedTariffCode = "7890.12",
        )

        val options = produce(productWith(optionWithTariffs), shouldRedactTariffCodes = true)

        with(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>())) {
            assertThat(tariffCode).isNull()
            assertThat(predictedTariffCode).isNull()
        }
    }

    @Test
    fun `keeps tariff codes when redaction is not requested`() {
        val optionWithTariffs = option(availableUnits = 1L).copy(tariffCode = "1234.56")

        val options = produce(productWith(optionWithTariffs))

        assertThat(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>()).tariffCode).isEqualTo("1234.56")
    }

    @Test
    fun `skips options without a token, which cannot be keyed`() {
        val product = Product(
            token = PRODUCT_TOKEN,
            options = listOf(option(availableUnits = 1L), ProductOption(productToken = PRODUCT_TOKEN)),
        )

        val options = produce(product)

        assertThat(options.keys).containsExactly(OPTION_TOKEN.toToken<PRODUCT_OPTION>())
    }

    @Test
    fun `serves the session's geo price`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD
        stubGeoPrice(CAN_PRICE)

        with(producePricedOption(RETAILER_SESSION)) {
            assertThat(wholesalePrice).isEqualTo(moneyOf(12_00L, CurrencyUnit.CAD))
            assertThat(wholesalePriceCents).isEqualTo(12_00L)
            assertThat(retailPrice).isEqualTo(moneyOf(24_00L, CurrencyUnit.CAD))
            assertThat(retailPriceCents).isEqualTo(24_00L)
        }
    }

    @Test
    fun `converts the geo price into the session currency`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD

        with(producePricedOption(RETAILER_SESSION)) {
            assertThat(wholesalePrice).isEqualTo(moneyChanger.convert(USA_PRICE.wholesalePrice!!, CurrencyUnit.CAD))
            assertThat(wholesalePriceCents).isEqualTo(13_00L)
            assertThat(retailPrice).isEqualTo(moneyChanger.convert(USA_PRICE.retailPrice!!, CurrencyUnit.CAD))
            assertThat(retailPriceCents).isEqualTo(26_00L)
        }
    }

    @Test
    fun `falls back to the USA price when no geo price resolves`() {
        stubGeoPrice(null)

        with(producePricedOption(RETAILER_SESSION)) {
            assertThat(wholesalePrice).isEqualTo(USA_PRICE.wholesalePrice)
            assertThat(retailPrice).isEqualTo(USA_PRICE.retailPrice)
        }
    }

    @Test
    fun `keeps the USA price for a brand whose shop currency is USD`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        stubGeoPrice(CAN_PRICE)

        with(producePricedOption(FakeBrandSessionData(BRAND_TOKEN))) {
            assertThat(wholesalePrice).isEqualTo(USA_PRICE.wholesalePrice)
            assertThat(retailPrice).isEqualTo(USA_PRICE.retailPrice)
        }
    }

    @Test
    fun `leaves prices unset when the option has no price to serve`() {
        val option = PRICED_OPTION.copy(prices = listOf())
        stubGeoPrice(null)

        with(producePricedOption(RETAILER_SESSION, option)) {
            assertThat(wholesalePrice).isNull()
            assertThat(retailPrice).isNull()
        }
    }

    @Test
    fun `hides the wholesale price from a logged-out session`() {
        with(producePricedOption(FakeLoggedOutSessionData)) {
            assertThat(wholesalePrice).isNull()
            assertThat(wholesalePriceCents).isNull()
            assertThat(retailPrice).isEqualTo(USA_PRICE.retailPrice)
        }
    }

    @Test
    fun `discounts the converted wholesale price in the session currency`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD
        stubGeoPrice(CAN_PRICE)
        stubPromoPrice(price = CAN_PRICE.wholesalePrice!!, targetCurrency = CurrencyUnit.CAD)

        with(producePricedOption(RETAILER_SESSION)) {
            assertThat(wholesalePromoPrice).isEqualTo(PROMO_PRICE)
            assertThat(prices).allSatisfy { assertThat(it.wholesalePromoPrice).isNull() }
        }
    }

    @Test
    fun `does not convert the promo price for a brand`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = USA_PROMO_PRICE)
        stubPromoPrice(price = CAN_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = CAN_PROMO_PRICE)

        with(producePricedOption(FakeBrandSessionData(BRAND_TOKEN))) {
            assertThat(wholesalePromoPrice).isEqualTo(USA_PROMO_PRICE)
            assertThat(prices).containsExactly(
                USA_PRICE.copy(wholesalePromoPrice = USA_PROMO_PRICE),
                CAN_PRICE.copy(wholesalePromoPrice = CAN_PROMO_PRICE),
            )
        }
    }

    @Test
    fun `prices each per-country entry's promo in the session currency while keeping entry wholesale prices native for an employee`() {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD
        stubGeoPrice(CAN_PRICE)
        val convertedUsaPromo = ItemPromoPrice(
            discountBps = 25_00L,
            discountedItemPrice = moneyOf(9_75L, CurrencyUnit.CAD),
        )
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = CurrencyUnit.CAD, promoPrice = convertedUsaPromo)
        stubPromoPrice(price = CAN_PRICE.wholesalePrice!!, targetCurrency = CurrencyUnit.CAD, promoPrice = CAN_PROMO_PRICE)

        with(producePricedOption(FakeEmployeeSessionData)) {
            assertThat(wholesalePromoPrice).isEqualTo(CAN_PROMO_PRICE)
            assertThat(prices).containsExactly(
                USA_PRICE.copy(wholesalePromoPrice = convertedUsaPromo),
                CAN_PRICE.copy(wholesalePromoPrice = CAN_PROMO_PRICE),
            )
            assertThat(prices.first().wholesalePrice!!.currency).isEqualTo(CurrencyUnit.USD.code)
            assertThat(prices.first().wholesalePromoPrice!!.discountedItemPrice!!.currency).isEqualTo(CurrencyUnit.CAD.code)
        }
    }

    @Test
    fun `leaves per-country promo prices unset for a user of another brand`() {
        val otherBrandToken = Token.generate<BRAND>()
        every { brandCatalogCurrencyProvider.get(otherBrandToken) } returns CurrencyUnit.USD
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null)

        with(producePricedOption(FakeBrandSessionData(otherBrandToken))) {
            assertThat(wholesalePromoPrice).isEqualTo(PROMO_PRICE)
            assertThat(prices).allSatisfy { assertThat(it.wholesalePromoPrice).isNull() }
        }
    }

    @Test
    fun `skips option price entries without a wholesale price when augmenting promo prices`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        val unpricedEntry = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
            wholesalePrice = null,
            retailPrice = moneyOf(24_00L, CurrencyUnit.CAD),
        )
        val option = PRICED_OPTION.copy(prices = listOf(USA_PRICE, unpricedEntry))
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = USA_PROMO_PRICE)

        val result = producePricedOption(FakeBrandSessionData(BRAND_TOKEN), option)

        assertThat(result.prices).containsExactly(
            USA_PRICE.copy(wholesalePromoPrice = USA_PROMO_PRICE),
            unpricedEntry,
        )
    }

    @Test
    fun `keeps option price entry unchanged when calculator returns no promo price`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = USA_PROMO_PRICE)
        stubPromoPrice(price = CAN_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = null)

        val result = producePricedOption(FakeBrandSessionData(BRAND_TOKEN))

        assertThat(result.prices).containsExactly(
            USA_PRICE.copy(wholesalePromoPrice = USA_PROMO_PRICE),
            CAN_PRICE,
        )
    }

    @Test
    fun `replaces existing option price wholesale promo price when calculator returns a promo`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = USA_PROMO_PRICE)

        val result = producePricedOption(FakeBrandSessionData(BRAND_TOKEN), OPTION_WITH_STALE_PROMO)

        assertThat(result.prices).containsExactly(USA_PRICE.copy(wholesalePromoPrice = USA_PROMO_PRICE))
        assertInvariantViolationRecorded("pdp-option-price-already-has-promo", ProductArea.PRODUCT_PAGE)
    }

    @Test
    fun `keeps existing option price wholesale promo price when calculator returns no promo`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = null, promoPrice = null)

        val result = producePricedOption(FakeBrandSessionData(BRAND_TOKEN), OPTION_WITH_STALE_PROMO)

        assertThat(result.prices).containsExactly(USA_PRICE.copy(wholesalePromoPrice = STALE_PROMO_PRICE))
        assertInvariantViolationRecorded("pdp-option-price-already-has-promo", ProductArea.PRODUCT_PAGE)
    }

    @Test
    fun `leaves the promo price unset when no promo applies`() {
        assertThat(producePricedOption(RETAILER_SESSION).wholesalePromoPrice).isNull()
    }

    @Test
    fun `hides the promo price from a logged-out session`() {
        stubPromoPrice(price = USA_PRICE.wholesalePrice!!, targetCurrency = CurrencyUnit.USD)

        with(producePricedOption(FakeLoggedOutSessionData)) {
            assertThat(wholesalePromoPrice).isNull()
            assertThat(prices).allSatisfy { assertThat(it.wholesalePromoPrice).isNull() }
        }
    }

    @Test
    fun `serves each option's produced tester prices`() {
        val optionTesterPrices = TesterPricesProducer.OptionTesterPrices(
            testerPrice = moneyOf(9_00L, CurrencyUnit.EUR),
            testerPriceCents = 9_00L,
            testerPromoPrice = ItemPromoPrice(discountBps = 10_00L),
        )
        val testerPrices = NO_TESTER_PRICES.copy(
            options = mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to optionTesterPrices),
        )
        val usdOption = option(availableUnits = 1L).copy(
            testerPrice = moneyOf(10_00L, CurrencyUnit.USD),
            testerPriceCents = 10_00L,
        )

        val options = produce(productWith(usdOption), testerPrices = testerPrices)

        with(options.getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>())) {
            assertThat(testerPrice).isEqualTo(optionTesterPrices.testerPrice)
            assertThat(testerPriceCents).isEqualTo(9_00L)
            assertThat(testerPromoPrice).isEqualTo(optionTesterPrices.testerPromoPrice)
        }
    }

    private fun stubPromoPrice(
        price: FaireMoney,
        targetCurrency: CurrencyUnit?,
        promoPrice: ItemPromoPrice? = PROMO_PRICE,
    ) {
        every { calculator.isEmpty() } returns false
        every {
            calculator.calculateProductOptionPromoPrice(
                product = PRODUCT_DATA,
                price = price,
                targetCurrency = targetCurrency,
            )
        } returns promoPrice
    }

    private fun stubInventory(result: Map<OptionInventoryKey, InventoryQuantity>) {
        every { inventoryFetcher.getAvailableUnits(any()) } returns result
    }

    private fun stubGeoPrice(price: ProductOption.Price?) {
        every { productOptionPriceProvider.get(any<List<ProductOption>>(), null, null) } returns
            mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to price)
    }

    private fun produce(
        product: Product,
        shouldRedactTariffCodes: Boolean = false,
        sessionData: SessionData = RETAILER_SESSION,
        testerPrices: TesterPricesProducer.TesterPrices = NO_TESTER_PRICES,
    ): Map<Token<PRODUCT_OPTION>, ProductOption> {
        return producer.produces(
            product = product,
            shouldRedactTariffCodes = shouldRedactTariffCodes,
            sessionData = sessionData,
            brandProductPromoPriceCalculator = calculator,
            testerPrices = testerPrices,
        )
    }

    private fun producePricedOption(sessionData: SessionData, option: ProductOption = PRICED_OPTION): ProductOption {
        return produce(productWith(option), sessionData = sessionData).getValue(OPTION_TOKEN.toToken<PRODUCT_OPTION>())
    }

    private fun option(availableUnits: Long?): ProductOption {
        return ProductOption(
            token = OPTION_TOKEN,
            productToken = PRODUCT_TOKEN,
            availableUnits = availableUnits,
        )
    }

    private fun productWith(vararg options: ProductOption): Product {
        return Product(token = PRODUCT_TOKEN, brandToken = BRAND_TOKEN.id, options = options.toList())
    }
}
