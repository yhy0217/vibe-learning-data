package com.faire.product_promo_messages

import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.QuantifiedItemPromoPrice
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.brand.promos.TieredBrandPromoSelector.AppliedBrandPromoAndSelectionSubtotalUSD
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.layout.persistence.ProductOptionQueries
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class AppliedBrandPromoCalculatorTest {
    private val moneyChanger = mockk<MoneyChanger>()
    private val productPromoPriceCalculator = mockk<BrandProductPromoPriceCalculator>()
    private val calculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>()
    private val tieredBrandPromoSelector = mockk<TieredBrandPromoSelector>()
    private val brandCartShipmentsCalculator = mockk<BrandCartShipmentsCalculator>()
    private val brandMinimums = mockk<BrandMinimums>()
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher>()
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader>()
    private val transactor = mockk<Transactor>()
    private val replicaSession = mockk<ReadSession>(relaxed = true)
    private val primarySession = mockk<ReadSession>(relaxed = true)
    private val clock = TestClock(DateTime.parse("2026-11-03T00:00:00Z"))
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()

    private val calculator = AppliedBrandPromoCalculator(
        moneyChanger = moneyChanger,
        brandProductPromoPriceCalculatorFactory = calculatorFactory,
        tieredBrandPromoSelector = tieredBrandPromoSelector,
        brandCartShipmentsCalculator = brandCartShipmentsCalculator,
        brandMinimums = brandMinimums,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        preorderMinimumGroupingLoader = preorderMinimumGroupingLoader,
        transactor = transactor,
        clock = clock,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val shippableProductToken = Token.generate<PRODUCT>()
    private val preorderProductToken = Token.generate<PRODUCT>()

    private val retailer = Retailer(token = retailerToken.id, createdAt = 1L, country = "USA")
    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private val appliedPromo = BrandPromo(token = Token.generate<BRAND_PROMO>().id, discountBps = 0)
    private val promoCollection = BrandPromoCollection(token = Token.generate<BRAND_PROMO>().id)

    private val productsByToken = mapOf(
        shippableProductToken to LayoutProduct(token = shippableProductToken.id, preorderable = false),
        preorderProductToken to LayoutProduct(token = preorderProductToken.id, preorderable = true),
    )

    private var selectorResult = listOf<AppliedBrandPromoAndSelectionSubtotalUSD>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionQueries)
        selectorResult = listOf(selection(appliedPromo))
        every { calculatorFactory.createForProducts(any(), retailerToken) } returns productPromoPriceCalculator
        every { productPromoPriceCalculator.calculateCartItemTotalPrices(any<CartItemData>(), any()) } returns null
        every { moneyChanger.convert(any<FaireMoney>(), USD) } answers { firstArg() }
        every {
            tieredBrandPromoSelector.getSortedAppliedPromosAndSelectionSubtotalUSD(
                retailerToken = retailerToken,
                brandPromoCollections = listOf(promoCollection),
                cartItemsAvailableToShipTotal = any(),
                cartItemsTotal = any(),
            )
        } answers { selectorResult }
        every { preorderMinimumGroupingLoader.load(setOf(brandToken)) } returns mapOf(brandToken to WITH_ATS_ORDERS)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductOptionQueries)
    }

    @Test
    fun `returns the promo the selector picks for the cart totals`() {
        assertThat(selectAppliedPromo(listOf(cartItem(shippableProductToken, quantity = 2L)))).isEqualTo(appliedPromo)
    }

    @Test
    fun `excludes preorderable products from the available to ship total`() {
        val totals = calculateTotals(
            listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(preorderProductToken, quantity = 3L, priceCents = 500L),
            ),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(3_500L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
    }

    @Test
    fun `adds the tester price once per cart item rather than per unit`() {
        val totals = calculateTotals(
            listOf(
                cartItem(
                    shippableProductToken,
                    quantity = 3L,
                    priceCents = 1_000L,
                    testerPriceCents = 250L,
                    includesTester = true,
                ),
            ),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(3_250L, USD))
    }

    @Test
    fun `ignores the tester price when the cart item does not include a tester`() {
        val totals = calculateTotals(
            listOf(cartItem(shippableProductToken, priceCents = 1_000L, testerPriceCents = 250L)),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(1_000L, USD))
    }

    @Test
    fun `prefers the product promo price over the currency converted item total`() {
        every {
            productPromoPriceCalculator.calculateCartItemTotalPrices(any<CartItemData>(), any())
        } returns QuantifiedItemPromoPrice(
            brandPromo = appliedPromo,
            itemPrice = moneyOf(400L, USD),
            quantity = 2L,
        )

        val totals = calculateTotals(listOf(cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(800L, USD))
    }

    @Test
    fun `converts item prices into the requested currency`() {
        every { moneyChanger.convert(any<FaireMoney>(), USD) } returns moneyOf(700L, USD)

        val totals = calculateTotals(listOf(cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(1_400L, USD))
    }

    @Test
    fun `returns no promo when the selector picks none`() {
        selectorResult = listOf()

        assertThat(selectAppliedPromo(listOf(cartItem(shippableProductToken)))).isNull()
    }

    @Test
    fun `returns no promo for an empty cart`() {
        selectorResult = listOf(selection(promo = null))

        assertThat(selectAppliedPromo(listOf())).isNull()
        assertThat(calculateTotals(listOf()).cartItemsTotal).isEqualTo(moneyOf(0L, USD))
        assertThat(calculateTotals(listOf()).cartItemsAvailableToShipTotal).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `opted-in brand cart uses shipment totals instead of the whole-brand-cart total`() {
        val item = cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)
        enableSeparateOrderMinimums()
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf(
            immediateOrderability(item.productOptionToken),
        )
        stubShipments(
            aboveMinimumTotal = moneyOf(8_888L, USD),
            aboveMinimumInStockTotal = moneyOf(4_444L, USD),
        )

        val totals = calculateTotals(listOf(item))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(8_888L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(4_444L, USD))
    }

    @Test
    fun `opted-in brand cart has zero available to ship when the in-stock shipment is below minimum`() {
        val item = cartItem(shippableProductToken, priceCents = 500L)
        enableSeparateOrderMinimums()
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf(
            immediateOrderability(item.productOptionToken),
        )
        stubShipments(
            aboveMinimumTotal = moneyOf(0L, USD),
            aboveMinimumInStockTotal = moneyOf(0L, USD),
        )

        val totals = calculateTotals(listOf(item))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(0L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `opted-in brand cart has zero available to ship when every shipment is a preorder`() {
        val item = cartItem(preorderProductToken, priceCents = 500L)
        enableSeparateOrderMinimums()
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf(
            ProductOptionQueries.ProductOptionAndOrderabilityData(
                productOptionToken = item.productOptionToken,
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = DateTime.parse("2027-06-01T00:00:00Z"),
                expectedShipWindowDays = 7,
            ),
        )
        stubShipments(
            aboveMinimumTotal = moneyOf(0L, USD),
            aboveMinimumInStockTotal = moneyOf(0L, USD),
        )

        val totals = calculateTotals(listOf(item))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(0L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `brand opted into separate order minimums but not per-ship-date grouping uses the whole-brand-cart total`() {
        enableSeparateOrderMinimums(grouping = WITH_ATS_ORDERS)

        val totals = calculateTotals(
            listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(preorderProductToken, quantity = 3L, priceCents = 500L),
            ),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(3_500L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
    }

    @Test
    fun `Faire Source launch-benefit brands use the whole-brand-cart total even when grouping is per-ship-date`() {
        enableSeparateOrderMinimums()
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                ENROLLED_WITH_BENEFITS_US,
                retailerToken,
            )
        } returns true

        val totals = calculateTotals(
            cartItems = listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(preorderProductToken, quantity = 3L, priceCents = 500L),
            ),
            brand = brand.copy(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(3_500L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
    }

    @Test
    fun `Faire Source brands still use shipment totals when the retailer is not Faire Source eligible`() {
        val item = cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)
        enableSeparateOrderMinimums()
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(
                ENROLLED_WITH_BENEFITS_US,
                retailerToken,
            )
        } returns false
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf(
            immediateOrderability(item.productOptionToken),
        )
        stubShipments(
            aboveMinimumTotal = moneyOf(8_888L, USD),
            aboveMinimumInStockTotal = moneyOf(4_444L, USD),
        )

        val totals = calculateTotals(
            cartItems = listOf(item),
            brand = brand.copy(fulfilledByFaireStatus = ENROLLED_WITH_BENEFITS_US),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(8_888L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(4_444L, USD))
    }

    @Test
    fun `skips replicated cart items with null projected price or quantity columns in whole-brand-cart totals`() {
        val totals = calculateTotals(
            listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(shippableProductToken, quantity = 1L, priceCents = null),
                cartItem(preorderProductToken, quantity = null, priceCents = 500L),
                cartItem(
                    shippableProductToken,
                    quantity = 1L,
                    priceCents = 750L,
                    testerPriceCents = null,
                    includesTester = true,
                ),
            ),
        )

        with(totals) {
            assertThat(cartItemsTotal).isEqualTo(moneyOf(2_000L, USD))
            assertThat(cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
        }
    }

    @Test
    fun `returns zero totals when every replicated cart item is missing projected columns`() {
        val totals = calculateTotals(
            listOf(
                cartItem(shippableProductToken, priceCents = null),
                cartItem(preorderProductToken, currency = null),
            ),
        )

        with(totals) {
            assertThat(cartItemsTotal).isEqualTo(moneyOf(0L, USD))
            assertThat(cartItemsAvailableToShipTotal).isEqualTo(moneyOf(0L, USD))
        }
    }

    @Test
    fun `skips incomplete cart items before calculating shipment totals`() {
        val validItem = cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)
        val incompleteItem = cartItem(shippableProductToken, quantity = 1L, priceCents = null)
        enableSeparateOrderMinimums()
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf(
            immediateOrderability(validItem.productOptionToken),
        )
        val shipmentCartItemTokens = mutableListOf<String>()
        stubShipments(
            aboveMinimumTotal = moneyOf(2_000L, USD),
            aboveMinimumInStockTotal = moneyOf(2_000L, USD),
        ) { passedItems ->
            shipmentCartItemTokens += passedItems.mapNotNull { it.token }
        }

        val totals = calculateTotals(listOf(validItem, incompleteItem))

        assertThat(shipmentCartItemTokens).containsExactly(validItem.cartItemToken.id)
        with(totals) {
            assertThat(cartItemsTotal).isEqualTo(moneyOf(2_000L, USD))
            assertThat(cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
        }
    }

    private fun selection(promo: BrandPromo?): AppliedBrandPromoAndSelectionSubtotalUSD = AppliedBrandPromoAndSelectionSubtotalUSD(
        appliedBrandPromoCollection = promoCollection,
        appliedBrandPromo = promo,
        subTotalToSelectBrandPromoInUSD = moneyOf(0L, USD),
        subTotalApplicableForDiscountInUSD = moneyOf(0L, USD),
    )

    private fun cartItem(
        productToken: Token<PRODUCT>,
        quantity: Long? = 1L,
        priceCents: Long? = 1_000L,
        currency: CurrencyUnit? = USD,
        testerPriceCents: Long? = 0L,
        testerPriceCurrency: CurrencyUnit? = USD,
        includesTester: Boolean = false,
    ): CartItemPromoDetail = CartItemPromoDetail(
        cartItemToken = Token.generate<CART_ITEM>(),
        productToken = productToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        quantity = quantity,
        priceCents = priceCents,
        currency = currency,
        testerPriceCents = testerPriceCents,
        testerPriceCurrency = testerPriceCurrency,
        includesTester = includesTester,
    )

    private fun calculateTotals(
        cartItems: List<CartItemPromoDetail>,
        brand: Brand = this.brand,
    ): AppliedBrandPromoCalculator.BrandCartTotals = calculator.calculateBrandCartTotals(
        retailer = retailer,
        brand = brand,
        cartItems = cartItems,
        productsByToken = productsByToken,
        currency = USD,
    )

    private fun selectAppliedPromo(cartItems: List<CartItemPromoDetail>): BrandPromo? {
        return calculator.selectAppliedBrandPromo(
            retailerToken = retailerToken,
            promoCollection = promoCollection,
            totals = calculateTotals(cartItems),
        )
    }

    private fun enableSeparateOrderMinimums(grouping: PreorderMinimumGrouping = PER_SHIP_DATE) {
        every { preorderMinimumGroupingLoader.load(setOf(brandToken)) } returns mapOf(brandToken to grouping)
        every { layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(brandToken)) } returns
            BrandMinimums.BrandMinimumsRetailer(
                token = retailerToken,
                orderMinimumOverrides = listOf(),
                country = null,
                state = null,
                lastOrderAt = null,
                prioritizeReorderMin = false,
            )
        every { brandMinimums.getEffectiveBrandMinimum(any(), any(), any()) } returns moneyOf(0L, USD)
        every {
            transactor.callReplicaReadOnly<List<ProductOptionQueries.ProductOptionAndOrderabilityData>>(any())
        } answers {
            firstArg<(ReadSession) -> List<ProductOptionQueries.ProductOptionAndOrderabilityData>>()(replicaSession)
        }
        every {
            transactor.callPrimaryReadOnly<List<ProductOptionQueries.ProductOptionAndOrderabilityData>>(any(), any())
        } answers {
            secondArg<(ReadSession) -> List<ProductOptionQueries.ProductOptionAndOrderabilityData>>()(primarySession)
        }
        every { ProductOptionQueries.getOrderabilityByTokens(replicaSession, any()) } returns listOf()
        every { ProductOptionQueries.getOrderabilityByTokens(primarySession, any()) } returns listOf()
    }

    private fun immediateOrderability(productOptionToken: Token<PRODUCT_OPTION>): ProductOptionQueries.ProductOptionAndOrderabilityData =
        ProductOptionQueries.ProductOptionAndOrderabilityData(
            productOptionToken = productOptionToken,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            expectedShipDate = null,
            expectedShipWindowDays = null,
        )

    private fun stubShipments(
        aboveMinimumTotal: FaireMoney,
        aboveMinimumInStockTotal: FaireMoney,
        onCalculate: (List<CartItem>) -> Unit = {},
    ) {
        val shipments = mockk<BrandCartShipments>()
        every { shipments.aboveMinimumTotal } returns aboveMinimumTotal
        every { shipments.aboveMinimumInStockTotal } returns aboveMinimumInStockTotal
        every { brandCartShipmentsCalculator.calculate(any(), any(), any(), any()) } answers {
            onCalculate(firstArg())
            shipments
        }
    }
}
