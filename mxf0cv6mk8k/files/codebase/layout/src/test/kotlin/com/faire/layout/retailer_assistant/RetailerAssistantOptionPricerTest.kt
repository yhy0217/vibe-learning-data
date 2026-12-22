package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.brand.catalog.FakeBrandCatalogCurrencyProvider
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.ProductCustomizationData
import com.faire.brand.promos.ProductData
import com.faire.brand.promos.QuantifiedItemPromoPrice
import com.faire.brand.promos.applyToProductPrice
import com.faire.brand.promos.convertOrThrow
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.observability.invariant.Invariant
import com.faire.core.protos.purchasableOptions
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.product.CustomizationClientSupportResolver
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.product.ProductOptionPriceProvider
import com.faire.product_detail_page.ProductOptionSessionPricer
import com.faire.product_detail_page.producers.GeoPriceSwapResolver
import com.faire.product_detail_page.producers.ProductCustomizationsProducer
import com.faire.product_detail_page.producers.ProductOptionsProducer
import com.faire.product_detail_page.producers.TesterPricesProducer
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Int64Range
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import com.faire.proto.data.WholesalePriceByQuantity
import com.faire.proto.geo.GeoConstraint
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.math.RoundingMode

private const val PRODUCT_TOKEN = "p_1"
private const val OPTION_TOKEN = "po_1"
private const val BRAND_PROMO_DISCOUNT_BPS = 33_00L
private const val USD_TO_EUR = 0.87
private const val GBP_TO_EUR = 1.15
private const val EUR_TO_USD = 1.0833
private const val UNPARSEABLE_CURRENCY = "NOT_A_CURRENCY"

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_SESSION = FakeRetailerSessionData(Token.generate<RETAILER>())
private val SESSION_CURRENCY = CurrencyUnit.EUR

private val USA_PRICE = ProductOption.Price(
    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
    wholesalePrice = moneyOf(10_01L, CurrencyUnit.USD),
    retailPrice = moneyOf(21_99L, CurrencyUnit.USD),
)
private val CUSTOMIZATION_CHARGE = moneyOf(2_03L, CurrencyUnit.USD)

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantOptionPricerTest {
    private val moneyChanger = FakeMoneyChanger()
    private val productOptionPriceProvider = mockk<ProductOptionPriceProvider>()
    private val geoSpecificPriceRetriever = mockk<GeoSpecificPriceRetriever>()
    private val inventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher>()
    private val promoCalculator = PercentBrandPromoPriceCalculator(moneyChanger, BRAND_PROMO_DISCOUNT_BPS)

    private val sessionPricer = ProductOptionSessionPricer(
        geoPriceSwapResolver = GeoPriceSwapResolver(
            brandCatalogCurrencyProvider = FakeBrandCatalogCurrencyProvider(),
            brandPreviewInformationProvider = mockk<BrandPreviewInformationProvider>(),
        ),
        moneyChanger = moneyChanger,
        productOptionPriceProvider = productOptionPriceProvider,
        invariantFactory = mockk<Invariant.Factory> {
            every { create(any<Logger>()) } answers { Invariant.createStandalone(firstArg()) }
        },
    )
    private val pricer = RetailerAssistantOptionPricer(
        productOptionSessionPricer = sessionPricer,
        geoSpecificPriceRetriever = geoSpecificPriceRetriever,
        sessionDataProvider = StaticSessionDataProvider(RETAILER_SESSION),
        moneyChanger = moneyChanger,
    )
    private val productOptionsProducer = ProductOptionsProducer(
        productOptionAvailableInventoryFetcher = inventoryFetcher,
        productOptionSessionPricer = sessionPricer,
        userSessionCurrencyProvider = FakeUserSessionCurrencyProvider(SESSION_CURRENCY),
    )

    @BeforeEach
    fun setUp() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.USD, SESSION_CURRENCY, USD_TO_EUR)
        every { productOptionPriceProvider.get(any<List<ProductOption>>(), null, null) } answers {
            firstArg<List<ProductOption>>().associate { it.token!!.toToken<PRODUCT_OPTION>() to it.prices.firstOrNull() }
        }
        every { inventoryFetcher.getAvailableUnits(any()) } returns mapOf()
        every { geoSpecificPriceRetriever.get(any<Map<Any, PricesMap<FaireMoney>>>(), null, null) } answers {
            firstArg<Map<Any, PricesMap<FaireMoney>>>().mapValues { CUSTOMIZATION_CHARGE }
        }
    }

    @Test
    fun `option prices in a EUR session with a percent brand promo match the product detail page`() {
        val product = product()

        val pdpOption = productOptionsProducer.produces(
            product = product,
            shouldRedactTariffCodes = false,
            sessionData = RETAILER_SESSION,
            brandProductPromoPriceCalculator = promoCalculator,
            testerPrices = TesterPricesProducer.TesterPrices(testerPrice = null, testerPromoPrice = null, options = mapOf()),
        ).getValue(OPTION_TOKEN.toToken())
        val raOption = pricer.price(listOf(product.toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .optionPricesByToken
            .getValue(OPTION_TOKEN.toToken())

        assertThat(raOption.wholesalePrice).isEqualTo(pdpOption.wholesalePrice)
        assertThat(raOption.retailPrice).isEqualTo(pdpOption.retailPrice)
        assertThat(raOption.wholesalePromoPrice?.discountedItemPrice)
            .isEqualTo(pdpOption.wholesalePromoPrice?.discountedItemPrice)
        assertThat(raOption.wholesalePromoPrice?.discountBps).isEqualTo(pdpOption.wholesalePromoPrice?.discountBps)
        assertThat(raOption.wholesalePromoPrice?.discountedItemPrice)
            .isEqualTo(discounted(moneyChanger.convert(USA_PRICE.wholesalePrice!!, SESSION_CURRENCY)))
    }

    @Test
    fun `a required surcharge is discounted and summed in the native currency before the bounds convert`() {
        val ranges = pricer.price(listOf(productWithRequiredCustomization().toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        val wholesale = USA_PRICE.wholesalePrice!!
        val listBound = moneyChanger.convert(wholesale + CUSTOMIZATION_CHARGE, SESSION_CURRENCY)
        val promoBound = moneyChanger.convert(discounted(wholesale) + discounted(CUSTOMIZATION_CHARGE), SESSION_CURRENCY)
        val promoBoundSummedAfterConversion = discounted(moneyChanger.convert(wholesale, SESSION_CURRENCY)).amountCents!! +
            discounted(moneyChanger.convert(CUSTOMIZATION_CHARGE, SESSION_CURRENCY)).amountCents!!
        assertThat(promoBound.amountCents).isNotEqualTo(promoBoundSummedAfterConversion)
        assertThat(ranges.wholesalePriceRange.lowerBound!!.amountAndCurrency()).isEqualTo(listBound.amountAndCurrency())
        assertThat(ranges.wholesalePromoPriceRange!!.lowerBound!!.amountAndCurrency())
            .isEqualTo(promoBound.amountAndCurrency())
    }

    @ParameterizedTest(name = "{0} surcharge")
    @ValueSource(strings = ["EUR", "GBP"])
    fun `a required surcharge in another currency is discounted in its own currency and added in the option currency`(
        chargeCurrency: String,
    ) {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.GBP, SESSION_CURRENCY, GBP_TO_EUR)
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.GBP, CurrencyUnit.USD, GBP_TO_EUR / USD_TO_EUR)
        val charge = moneyOf(2_03L, CurrencyUnit.of(chargeCurrency))
        every { geoSpecificPriceRetriever.get(any<Map<Any, PricesMap<FaireMoney>>>(), null, null) } answers {
            firstArg<Map<Any, PricesMap<FaireMoney>>>().mapValues { charge }
        }

        val ranges = pricer.price(listOf(productWithRequiredCustomization().toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        val wholesale = USA_PRICE.wholesalePrice!!
        assertThat(ranges.wholesalePriceRange.lowerBound!!.amountAndCurrency()).isEqualTo(
            moneyChanger.convert(wholesale + moneyChanger.convert(charge, CurrencyUnit.USD), SESSION_CURRENCY)
                .amountAndCurrency(),
        )
        assertThat(ranges.wholesalePromoPriceRange!!.lowerBound!!.amountAndCurrency()).isEqualTo(
            moneyChanger.convert(
                discounted(wholesale) + moneyChanger.convert(discounted(charge), CurrencyUnit.USD),
                SESSION_CURRENCY,
            ).amountAndCurrency(),
        )
    }

    @Test
    fun `a required surcharge promo price is the product detail page customization promo charge before conversion`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.USD, CurrencyUnit.CAD, 1.37)
        val surcharge = moneyOf(1_99L, CurrencyUnit.USD)
        every { geoSpecificPriceRetriever.get(any<Map<Any, PricesMap<FaireMoney>>>(), null, null) } answers {
            firstArg<Map<Any, PricesMap<FaireMoney>>>().mapValues { surcharge }
        }
        every { geoSpecificPriceRetriever.get(any<PricesMap<FaireMoney>>(), null, null) } returns surcharge
        val tenPercentPromo = PercentBrandPromoPriceCalculator(moneyChanger, discountBps = 10_00L)
        val product = productWithRequiredCustomization()
        val pdpCustomizationsProducer = ProductCustomizationsProducer(
            brandProductPromoPriceCalculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>(),
            customizationClientSupportResolver = mockk<CustomizationClientSupportResolver> {
                every { customizationsForClient(any()) } answers { firstArg() }
                every { customizationsV2ForClient(any()) } returns null
            },
            geoSpecificPriceRetriever = geoSpecificPriceRetriever,
            moneyChanger = moneyChanger,
            userSessionCurrencyProvider = FakeUserSessionCurrencyProvider(CurrencyUnit.CAD),
        )

        val pdpCustomization = pdpCustomizationsProducer.produces(
            product = product,
            sessionData = RETAILER_SESSION,
            brandProductPromoPriceCalculator = tenPercentPromo,
        ).customizations.single()
        val pricing = pricer.price(listOf(product.toPageProduct()), tenPercentPromo, CurrencyUnit.CAD)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        val ranges = pricing.ranges!!

        val pdpPromoCharge = pdpCustomization.additionalPromoCharge!!.discountedItemPrice!!
        val nativeWholesale = USA_PRICE.wholesalePrice!!
        val nativePromoWholesale = tenPercentPromo.brandPromo.applyToProductPrice(nativeWholesale).discountedItemPrice!!
        assertThat(pdpPromoCharge.amountAndCurrency()).isEqualTo(2_45L to CurrencyUnit.CAD.code)
        assertThat(pdpPromoCharge.beforeConversion().amountAndCurrency()).isEqualTo(1_79L to CurrencyUnit.USD.code)
        assertThat(raOption.wholesalePromoPrice!!.discountedItemPrice!!.currency).isEqualTo(CurrencyUnit.CAD.code)
        assertThat(ranges.wholesalePromoPriceRange!!.lowerBound!!.amountAndCurrency()).isEqualTo(
            moneyChanger.convert(nativePromoWholesale + pdpPromoCharge.beforeConversion(), CurrencyUnit.CAD)
                .amountAndCurrency(),
        )
        assertThat(ranges.wholesalePriceRange.lowerBound!!.amountAndCurrency()).isEqualTo(
            moneyChanger.convert(nativeWholesale + pdpCustomization.additionalCharge!!.beforeConversion(), CurrencyUnit.CAD)
                .amountAndCurrency(),
        )
    }

    @Test
    fun `estimated margin compares native retail and promo prices before conversion`() {
        val raOption = pricer.price(listOf(product().toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .optionPricesByToken
            .getValue(OPTION_TOKEN.toToken())

        val nativeRetailCents = USA_PRICE.retailPrice!!.amountCents!!
        val nativePromoCents = discounted(USA_PRICE.wholesalePrice!!).amountCents!!
        assertThat(raOption.retailPrice?.currency).isEqualTo(SESSION_CURRENCY.code)
        assertThat(raOption.wholesalePromoPrice?.discountedItemPrice?.currency).isEqualTo(SESSION_CURRENCY.code)
        assertThat(raOption.estimatedMarginBps).isEqualTo(marginBps(nativeRetailCents, nativePromoCents))
    }

    @Test
    fun `estimated margin stays at 5000 bps under a non unit FX rate`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.EUR, CurrencyUnit.USD, EUR_TO_USD)
        val eurPrice = USA_PRICE.copy(
            wholesalePrice = moneyOf(1_50L, CurrencyUnit.EUR),
            retailPrice = moneyOf(3_00L, CurrencyUnit.EUR),
        )
        val product = product().copy(options = listOf(product().options.single().copy(prices = listOf(eurPrice))))

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = CurrencyUnit.USD)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        assertThat(raOption.wholesalePrice!!.amountAndCurrency()).isEqualTo(1_62L to CurrencyUnit.USD.code)
        assertThat(raOption.retailPrice!!.amountAndCurrency()).isEqualTo(3_25L to CurrencyUnit.USD.code)
        assertThat(marginBps(raOption.retailPrice!!.amountCents!!, raOption.wholesalePrice!!.amountCents!!))
            .isEqualTo(50_15L)
        assertThat(raOption.estimatedMarginBps).isEqualTo(50_00L)
        assertThat(pricing.ranges!!.estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 50_00L, upperBound = 50_00L))
    }

    @Test
    fun `prepack per unit bounds divide in the native currency before conversion`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.EUR, CurrencyUnit.USD, EUR_TO_USD)
        val prepack = product().options.single().copy(
            type = ProductOption.Type.PRE_PACK,
            unitCountPerCartItem = 6L,
            prices = listOf(
                USA_PRICE.copy(
                    wholesalePrice = moneyOf(10_16L, CurrencyUnit.EUR),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.EUR),
                ),
            ),
        )
        val product = product().copy(options = listOf(prepack))

        val ranges = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = CurrencyUnit.USD)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        val convertedPackCents = moneyChanger.convert(moneyOf(10_16L, CurrencyUnit.EUR), CurrencyUnit.USD).amountCents!!
        assertThat(convertedPackCents.toBigDecimal().divide(6L.toBigDecimal(), 0, RoundingMode.HALF_UP).toLong())
            .isEqualTo(1_84L)
        assertThat(ranges.wholesalePriceRange.lowerBound!!.amountAndCurrency()).isEqualTo(1_83L to CurrencyUnit.USD.code)
    }

    @Test
    fun `drops an option price in an unparseable currency instead of passing it through unconverted`() {
        val unparseablePrice = USA_PRICE.copy(
            wholesalePrice = FaireMoney(amountCents = 10_01L, currency = UNPARSEABLE_CURRENCY),
            retailPrice = FaireMoney(amountCents = 21_99L, currency = UNPARSEABLE_CURRENCY),
        )
        val product = product().copy(options = listOf(product().options.single().copy(prices = listOf(unparseablePrice))))

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        assertThat(raOption.wholesalePrice).isNull()
        assertThat(raOption.retailPrice).isNull()
        assertThat(pricing.ranges).isNull()
    }

    @Test
    fun `drops every option price of a product whose required surcharge is in an unparseable currency`() {
        every { geoSpecificPriceRetriever.get(any<Map<Any, PricesMap<FaireMoney>>>(), null, null) } answers {
            firstArg<Map<Any, PricesMap<FaireMoney>>>().mapValues {
                FaireMoney(amountCents = 2_03L, currency = UNPARSEABLE_CURRENCY)
            }
        }

        val pricing = pricer.price(listOf(productWithRequiredCustomization().toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        assertThat(pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken()).wholesalePrice).isNull()
        assertThat(pricing.ranges).isNull()
    }

    @Test
    fun `drops every option price of a product whose required surcharge has no price for the session`() {
        every { geoSpecificPriceRetriever.get(any<Map<Any, PricesMap<FaireMoney>>>(), null, null) } answers {
            mapOf()
        }

        val pricing = pricer.price(listOf(productWithRequiredCustomization().toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        assertThat(pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken()).wholesalePrice).isNull()
        assertThat(pricing.ranges).isNull()
    }

    @Test
    fun `leaves options without a token out of the session price lookup`() {
        val option = product().options.single()
        val product = product().copy(options = listOf(option, option.copy(token = null)))

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        assertThat(pricing.optionPricesByToken.keys).containsExactly(OPTION_TOKEN.toToken())
        assertThat(pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken()).wholesalePrice?.currency)
            .isEqualTo(SESSION_CURRENCY.code)
    }

    @ParameterizedTest(name = "retailCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `omits a retail price that is not positive`(retailCents: Long) {
        val nonPositiveRetail = USA_PRICE.copy(retailPrice = moneyOf(retailCents, CurrencyUnit.USD))
        val product = product().copy(options = listOf(product().options.single().copy(prices = listOf(nonPositiveRetail))))

        val raOption = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .optionPricesByToken
            .getValue(OPTION_TOKEN.toToken())

        assertThat(raOption.wholesalePrice?.currency).isEqualTo(SESSION_CURRENCY.code)
        assertThat(raOption.retailPrice).isNull()
    }

    @ParameterizedTest(name = "allowSalesWhenOutOfStock={0}")
    @ValueSource(booleans = [false, true])
    fun `the price range pool is the purchasable options whatever their inventory`(allowSalesWhenOutOfStock: Boolean) {
        val soldOut = pricedOption("po_sold_out", wholesaleCents = 1_00L).copy(availableUnits = 0L)
        val options = listOf(
            pricedOption("po_in_stock", wholesaleCents = 10_00L),
            soldOut,
            pricedOption("po_paused", wholesaleCents = 50L).copy(state = Product.State.SALES_PAUSED),
            pricedOption("po_draft", wholesaleCents = 99_00L).copy(lifecycleState = Product.LifecycleState.DRAFT),
        )
        val product = product().copy(options = options, allowSalesWhenOutOfStock = allowSalesWhenOutOfStock)

        val ranges = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        val purchasableWholesaleCents = product.purchasableOptions()
            .map { moneyChanger.convert(it.prices.single().wholesalePrice!!, SESSION_CURRENCY).amountCents!! }
        assertThat(purchasableWholesaleCents).hasSize(if (allowSalesWhenOutOfStock) 3 else 2)
        assertThat(RetailerAssistantOptionStockCalculator.isInStock(soldOut, allowSalesWhenOutOfStock))
            .isEqualTo(allowSalesWhenOutOfStock)
        assertThat(ranges.wholesalePriceRange.lowerBound?.amountCents).isEqualTo(purchasableWholesaleCents.min())
        assertThat(ranges.wholesalePriceRange.upperBound?.amountCents).isEqualTo(purchasableWholesaleCents.max())
    }

    @Test
    fun `omits promo prices and falls back to list wholesale for a 100 percent off promo`() {
        val fullDiscountPromo = PercentBrandPromoPriceCalculator(moneyChanger, discountBps = 10_000L)

        val pricing = pricer.price(listOf(product().toPageProduct()), fullDiscountPromo, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        val ranges = pricing.ranges!!
        val expectedWholesale = moneyChanger.convert(USA_PRICE.wholesalePrice!!, SESSION_CURRENCY)
        val expectedRetail = moneyChanger.convert(USA_PRICE.retailPrice!!, SESSION_CURRENCY)
        val expectedMargin = marginBps(USA_PRICE.retailPrice!!.amountCents!!, USA_PRICE.wholesalePrice!!.amountCents!!)
        with(raOption) {
            assertThat(wholesalePrice).isEqualTo(expectedWholesale)
            assertThat(wholesalePromoPrice).isNull()
            assertThat(retailPrice).isEqualTo(expectedRetail)
            assertThat(estimatedMarginBps).isEqualTo(expectedMargin)
        }
        with(ranges) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency())
                .isEqualTo(expectedWholesale.amountAndCurrency())
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(estimatedMarginBpsRange)
                .isEqualTo(Int64Range(lowerBound = expectedMargin, upperBound = expectedMargin))
            assertThat(minOrderableAmount!!.amountAndCurrency()).isEqualTo(expectedWholesale.amountAndCurrency())
        }
    }

    @Test
    fun `omits promo prices and falls back to list wholesale with a required surcharge for a 100 percent off promo`() {
        val fullDiscountPromo = PercentBrandPromoPriceCalculator(moneyChanger, discountBps = 10_000L)

        val pricing = pricer.price(
            listOf(productWithRequiredCustomization().toPageProduct()),
            fullDiscountPromo,
            SESSION_CURRENCY,
        ).getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        val ranges = pricing.ranges!!
        val listWithSurcharge = USA_PRICE.wholesalePrice!! + CUSTOMIZATION_CHARGE
        val expectedConvertedList = moneyChanger.convert(listWithSurcharge, SESSION_CURRENCY)
        val expectedMargin = marginBps(USA_PRICE.retailPrice!!.amountCents!!, listWithSurcharge.amountCents!!)
        with(raOption) {
            assertThat(wholesalePromoPrice).isNull()
            assertThat(estimatedMarginBps).isEqualTo(expectedMargin)
        }
        with(ranges) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency())
                .isEqualTo(expectedConvertedList.amountAndCurrency())
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(estimatedMarginBpsRange)
                .isEqualTo(Int64Range(lowerBound = expectedMargin, upperBound = expectedMargin))
            assertThat(minOrderableAmount!!.amountAndCurrency())
                .isEqualTo(expectedConvertedList.amountAndCurrency())
        }
    }

    @ParameterizedTest(name = "wholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `omits a non positive wholesale price and leaves ranges unset when no option has a positive wholesale price`(
        wholesaleCents: Long,
    ) {
        val nonPositiveWholesale = USA_PRICE.copy(wholesalePrice = moneyOf(wholesaleCents, CurrencyUnit.USD))
        val product = product().copy(
            options = listOf(product().options.single().copy(prices = listOf(nonPositiveWholesale))),
        )

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        with(raOption) {
            assertThat(wholesalePrice).isNull()
            assertThat(wholesalePromoPrice).isNull()
            assertThat(retailPrice).isEqualTo(moneyChanger.convert(USA_PRICE.retailPrice!!, SESSION_CURRENCY))
            assertThat(estimatedMarginBps).isNull()
        }
        assertThat(pricing.ranges).isNull()
    }

    @ParameterizedTest(name = "wholesaleCents={0}")
    @ValueSource(longs = [0L, -1L])
    fun `omits a non positive wholesale option while computing ranges from positive options`(wholesaleCents: Long) {
        val nonPositiveOption = pricedOption("po_non_positive", wholesaleCents = wholesaleCents)
        val positiveOption = pricedOption(OPTION_TOKEN, wholesaleCents = 10_01L)
        val product = product().copy(options = listOf(nonPositiveOption, positiveOption))

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val expectedWholesale = moneyChanger.convert(moneyOf(10_01L, CurrencyUnit.USD), SESSION_CURRENCY)
        with(pricing.optionPricesByToken.getValue(nonPositiveOption.token!!.toToken())) {
            assertThat(wholesalePrice).isNull()
            assertThat(estimatedMarginBps).isNull()
            assertThat(retailPrice).isEqualTo(moneyChanger.convert(USA_PRICE.retailPrice!!, SESSION_CURRENCY))
        }
        with(pricing.ranges!!) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency())
                .isEqualTo(expectedWholesale.amountAndCurrency())
            assertThat(minOrderableAmount!!.amountAndCurrency()).isEqualTo(expectedWholesale.amountAndCurrency())
        }
    }

    @Test
    fun `omits wholesale price and ranges when a positive native wholesale price rounds to zero after FX`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.CAD, CurrencyUnit.USD, 0.4)
        val cadPrice = USA_PRICE.copy(
            wholesalePrice = moneyOf(1L, CurrencyUnit.CAD),
            retailPrice = moneyOf(4L, CurrencyUnit.CAD),
        )
        val product = product().copy(options = listOf(product().options.single().copy(prices = listOf(cadPrice))))

        val pricing = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = CurrencyUnit.USD)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        with(raOption) {
            assertThat(wholesalePrice).isNull()
            assertThat(wholesalePromoPrice).isNull()
            assertThat(retailPrice!!.amountAndCurrency()).isEqualTo(2L to CurrencyUnit.USD.code)
            assertThat(estimatedMarginBps).isEqualTo(75_00L)
        }
        assertThat(pricing.ranges).isNull()
    }

    @Test
    fun `omits promo price and falls back to list wholesale when a positive native promo rounds to zero after FX`() {
        moneyChanger.conversionRateRetriever.configureRate(CurrencyUnit.CAD, CurrencyUnit.USD, 0.4)
        val cadPrice = USA_PRICE.copy(
            wholesalePrice = moneyOf(2L, CurrencyUnit.CAD),
            retailPrice = moneyOf(4L, CurrencyUnit.CAD),
        )
        val product = product().copy(options = listOf(product().options.single().copy(prices = listOf(cadPrice))))
        val sixtyPercentPromo = PercentBrandPromoPriceCalculator(moneyChanger, discountBps = 60_00L)

        val pricing = pricer.price(listOf(product.toPageProduct()), sixtyPercentPromo, currency = CurrencyUnit.USD)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())

        val raOption = pricing.optionPricesByToken.getValue(OPTION_TOKEN.toToken())
        val ranges = pricing.ranges!!
        with(raOption) {
            assertThat(wholesalePrice!!.amountAndCurrency()).isEqualTo(1L to CurrencyUnit.USD.code)
            assertThat(wholesalePromoPrice).isNull()
            assertThat(retailPrice!!.amountAndCurrency()).isEqualTo(2L to CurrencyUnit.USD.code)
            assertThat(estimatedMarginBps).isEqualTo(75_00L)
        }
        with(ranges) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency()).isEqualTo(1L to CurrencyUnit.USD.code)
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(retailPriceRange!!.lowerBound!!.amountAndCurrency()).isEqualTo(2L to CurrencyUnit.USD.code)
            assertThat(estimatedMarginBpsRange).isEqualTo(Int64Range(lowerBound = 75_00L, upperBound = 75_00L))
            assertThat(minOrderableAmount!!.amountAndCurrency()).isEqualTo(1L to CurrencyUnit.USD.code)
        }
    }

    @Test
    fun `a for sale option with no units stays in the price range pool`() {
        val soldOut = pricedOption("po_sold_out", wholesaleCents = 1_00L).copy(availableUnits = 0L)
        val product = product().copy(options = listOf(pricedOption("po_in_stock", wholesaleCents = 10_00L), soldOut))

        val ranges = pricer.price(listOf(product.toPageProduct()), promoCalculator = null, currency = SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        val expectedSoldOut = moneyChanger.convert(moneyOf(1_00L, CurrencyUnit.USD), SESSION_CURRENCY)
        val expectedInStock = moneyChanger.convert(moneyOf(10_00L, CurrencyUnit.USD), SESSION_CURRENCY)
        assertThat(RetailerAssistantOptionStockCalculator.isInStock(soldOut, allowSalesWhenOutOfStock = false)).isFalse()
        with(ranges) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency())
                .isEqualTo(expectedSoldOut.amountAndCurrency())
            assertThat(inStockWholesalePriceRange!!.lowerBound!!.amountAndCurrency())
                .isEqualTo(expectedInStock.amountAndCurrency())
            assertThat(inStockWholesalePriceRange!!.upperBound!!.amountAndCurrency())
                .isEqualTo(expectedInStock.amountAndCurrency())
            assertThat(minOrderableAmount!!.amountAndCurrency())
                .isEqualTo(expectedSoldOut.amountAndCurrency())
        }
    }

    @Test
    fun `in-stock wholesale and promo ranges exclude out-of-stock options and include preorder options`() {
        val soldOut = pricedOption("po_sold_out", wholesaleCents = 5_00L).copy(availableUnits = 0L)
        val inStock = pricedOption("po_in_stock", wholesaleCents = 10_00L).copy(availableUnits = 5L)
        val preorder = pricedOption("po_preorder", wholesaleCents = 15_00L).copy(
            availableUnits = 0L,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
        )
        val product = product().copy(options = listOf(soldOut, inStock, preorder))

        val ranges = pricer.price(listOf(product.toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        with(ranges) {
            assertThat(wholesalePriceRange.lowerBound!!.amountAndCurrency())
                .isEqualTo(moneyChanger.convert(moneyOf(5_00L, CurrencyUnit.USD), SESSION_CURRENCY).amountAndCurrency())
            assertThat(wholesalePriceRange.upperBound!!.amountAndCurrency())
                .isEqualTo(moneyChanger.convert(moneyOf(15_00L, CurrencyUnit.USD), SESSION_CURRENCY).amountAndCurrency())
            assertThat(inStockWholesalePriceRange!!.lowerBound!!.amountAndCurrency())
                .isEqualTo(moneyChanger.convert(moneyOf(10_00L, CurrencyUnit.USD), SESSION_CURRENCY).amountAndCurrency())
            assertThat(inStockWholesalePriceRange!!.upperBound!!.amountAndCurrency())
                .isEqualTo(moneyChanger.convert(moneyOf(15_00L, CurrencyUnit.USD), SESSION_CURRENCY).amountAndCurrency())
            assertThat(wholesalePromoPriceRange!!.lowerBound!!.amountAndCurrency())
                .isEqualTo(
                    moneyChanger.convert(discounted(moneyOf(5_00L, CurrencyUnit.USD)), SESSION_CURRENCY)
                        .amountAndCurrency(),
                )
            assertThat(inStockWholesalePromoPriceRange!!.lowerBound!!.amountAndCurrency())
                .isEqualTo(
                    moneyChanger.convert(discounted(moneyOf(10_00L, CurrencyUnit.USD)), SESSION_CURRENCY)
                        .amountAndCurrency(),
                )
            assertThat(inStockWholesalePromoPriceRange!!.upperBound!!.amountAndCurrency())
                .isEqualTo(
                    moneyChanger.convert(discounted(moneyOf(15_00L, CurrencyUnit.USD)), SESSION_CURRENCY)
                        .amountAndCurrency(),
                )
        }
    }

    @Test
    fun `omits in-stock ranges when every option is out of stock`() {
        val soldOut = pricedOption("po_sold_out", wholesaleCents = 5_00L).copy(availableUnits = 0L)
        val product = product().copy(options = listOf(soldOut))

        val ranges = pricer.price(listOf(product.toPageProduct()), promoCalculator, SESSION_CURRENCY)
            .getValue(PRODUCT_TOKEN.toToken<PRODUCT>())
            .ranges!!

        with(ranges) {
            assertThat(wholesalePriceRange).isNotNull()
            assertThat(wholesalePromoPriceRange).isNotNull()
            assertThat(inStockWholesalePriceRange).isNull()
            assertThat(inStockWholesalePromoPriceRange).isNull()
        }
    }

    private fun marginBps(retailCents: Long, paidWholesaleCents: Long): Long {
        return (retailCents - paidWholesaleCents)
            .times(10_000L)
            .toBigDecimal()
            .divide(retailCents.toBigDecimal(), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    private fun discounted(price: FaireMoney): FaireMoney {
        return promoCalculator.brandPromo.applyToProductPrice(price).discountedItemPrice!!
    }

    private fun pricedOption(token: String, wholesaleCents: Long): ProductOption {
        return product().options.single().copy(
            token = token,
            prices = listOf(USA_PRICE.copy(wholesalePrice = moneyOf(wholesaleCents, CurrencyUnit.USD))),
        )
    }

    private fun productWithRequiredCustomization(): Product {
        return product().copy(
            customizations = listOf(
                ProductCustomization(token = "pcu_1", brandToken = BRAND_TOKEN.id, required = true, active = true),
            ),
        )
    }

    private fun product(): Product {
        return Product(
            token = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN.id,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            options = listOf(
                ProductOption(
                    token = OPTION_TOKEN,
                    productToken = PRODUCT_TOKEN,
                    brandToken = BRAND_TOKEN.id,
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    availableUnits = 5L,
                    prices = listOf(USA_PRICE),
                ),
            ),
        )
    }
}

private fun Product.toPageProduct(): RetailerAssistantPageProduct {
    return RetailerAssistantPageProduct(
        product = LayoutProduct(
            token = token,
            brandToken = brandToken,
            customizations = customizations,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        ),
        options = options,
    )
}

private fun FaireMoney.amountAndCurrency(): Pair<Long?, String?> = amountCents to currency

private fun FaireMoney.beforeConversion(): FaireMoney = FaireMoney(amountCents = originalAmountCents, currency = originalCurrency)

private class PercentBrandPromoPriceCalculator(
    private val moneyChanger: MoneyChanger,
    discountBps: Long,
) : BrandProductPromoPriceCalculator {
    val brandPromo = BrandPromo(token = "bp_1", discountBps = discountBps)

    override fun isEmpty(): Boolean = false

    override fun calculateProductOptionPromoPrice(
        product: ProductData,
        price: FaireMoney,
        targetCurrency: CurrencyUnit?,
        quantity: Long,
    ): ItemPromoPrice {
        return toTargetCurrency(brandPromo.applyToProductPrice(price, quantity), targetCurrency)
    }

    override fun calculateCustomizationPromoPrice(
        product: ProductData,
        customization: ProductCustomizationData,
        targetCurrency: CurrencyUnit?,
    ): ItemPromoPrice {
        return toTargetCurrency(brandPromo.applyToProductPrice(customization.additionalCharge), targetCurrency)
    }

    override fun calculateTesterPromoPrice(product: ProductData, targetCurrency: CurrencyUnit?): ItemPromoPrice? {
        throw UnsupportedOperationException()
    }

    override fun calculateCartItemTotalPrices(
        cartItem: CartItemData,
        targetCurrency: CurrencyUnit?,
    ): QuantifiedItemPromoPrice? {
        throw UnsupportedOperationException()
    }

    override fun calculateCartItemTotalPrices(
        productToken: Token<PRODUCT>,
        itemPrice: FaireMoney,
        quantity: Long,
        testerPrice: FaireMoney?,
        targetCurrency: CurrencyUnit?,
    ): QuantifiedItemPromoPrice? {
        throw UnsupportedOperationException()
    }

    override fun enhanceWholesalePriceByQuantityList(
        product: ProductData,
        wholesalePriceByQuantityList: List<WholesalePriceByQuantity>,
        targetCurrency: CurrencyUnit?,
        price: FaireMoney,
    ): List<WholesalePriceByQuantity> {
        throw UnsupportedOperationException()
    }

    private fun toTargetCurrency(itemPromoPrice: ItemPromoPrice, targetCurrency: CurrencyUnit?): ItemPromoPrice {
        if (targetCurrency == null) return itemPromoPrice
        return moneyChanger.convertOrThrow(itemPromoPrice, targetCurrency)
    }
}

private class StaticSessionDataProvider(private val sessionData: SessionData) : SessionDataProvider {
    override fun get(): SessionData = sessionData

    override fun getOrThrow(): SessionData = sessionData
}
