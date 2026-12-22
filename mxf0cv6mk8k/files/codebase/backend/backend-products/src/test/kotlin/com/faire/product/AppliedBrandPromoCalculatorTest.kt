package com.faire.product

import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.QuantifiedItemPromoPrice
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.brand.promos.TieredBrandPromoSelector.AppliedBrandPromoAndSelectionSubtotalUSD
import com.faire.carts.LeanBrandCart
import com.faire.carts.LeanCart
import com.faire.carts.LeanCartItem
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrand
import com.faire.core.cache.getProductsByTokens
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.money.MoneyChanger
import com.faire.orders.PreorderInfo
import com.faire.orders.PreorderInfoProvider
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class AppliedBrandPromoCalculatorTest {
    private val wireCache = mockk<WireCache>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val brandMinimums = mockk<BrandMinimums>()
    private val calculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>()
    private val productPromoPriceCalculator = mockk<BrandProductPromoPriceCalculator>()
    private val tieredBrandPromoSelector = mockk<TieredBrandPromoSelector>()
    private val brandCartShipmentsCalculator = mockk<BrandCartShipmentsCalculator>()
    private val preorderInfoProvider = mockk<PreorderInfoProvider>()
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader>()

    private val calculator = AppliedBrandPromoCalculator(
        wireCache = wireCache,
        moneyChanger = moneyChanger,
        brandMinimums = brandMinimums,
        brandProductPromoPriceCalculatorFactory = calculatorFactory,
        tieredBrandPromoSelector = tieredBrandPromoSelector,
        brandCartShipmentsCalculator = brandCartShipmentsCalculator,
        preorderInfoProvider = preorderInfoProvider,
        preorderMinimumGroupingLoader = preorderMinimumGroupingLoader,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val shippableProductToken = Token.generate<PRODUCT>()
    private val preorderProductToken = Token.generate<PRODUCT>()

    private val retailer = Retailer(token = retailerToken.id, createdAt = 1L, country = "USA")
    private val brand = Brand(token = brandToken.id, name = "Test Brand")
    private val appliedPromo = BrandPromo(token = Token.generate<BRAND_PROMO>().id, discountBps = 0)
    private val promoCollection = BrandPromoCollection(token = Token.generate<BRAND_PROMO_COLLECTION>().id)

    private var selectorResult = listOf<AppliedBrandPromoAndSelectionSubtotalUSD>()

    @BeforeEach
    fun setUp() {
        selectorResult = listOf(selection(appliedPromo))
        every { wireCache.getBrand(brandToken.id) } returns brand
        every { wireCache.getProductsByTokens(any()) } returns mapOf(
            shippableProductToken to Product(token = shippableProductToken.id, preorderable = false),
            preorderProductToken to Product(token = preorderProductToken.id, preorderable = true),
        )
        every { brandMinimums.getEffectiveBrandMinimum(any(), any(), any()) } returns moneyOf(0L, USD)
        every { calculatorFactory.createForProducts(any(), any()) } returns productPromoPriceCalculator
        every { productPromoPriceCalculator.calculateCartItemTotalPrices(any<CartItemData>(), any()) } returns null
        every { moneyChanger.convert(any<FaireMoney>(), USD) } answers { firstArg() }
        every { preorderMinimumGroupingLoader.load(setOf(brandToken)) } returns mapOf(brandToken to WITH_ATS_ORDERS)
        every {
            tieredBrandPromoSelector.getSortedAppliedPromosAndSelectionSubtotalUSD(
                retailerToken = any(),
                brandPromoCollections = listOf(promoCollection),
                cartItemsAvailableToShipTotal = any(),
                cartItemsTotal = any(),
            )
        } answers { selectorResult }
    }

    @Test
    fun `returns the promo the selector picks for the cart totals`() {
        val promo = selectAppliedPromo(listOf(cartItem(shippableProductToken, quantity = 2L)))

        assertThat(promo).isEqualTo(appliedPromo)
    }

    @Test
    fun `only cart items for the requested brand are counted`() {
        val totals = calculateTotals(
            listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(shippableProductToken, itemBrandToken = otherBrandToken, quantity = 5L, priceCents = 1_000L),
            ),
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(2_000L, USD))
    }

    @Test
    fun `preorderable products are excluded from the available to ship total`() {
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
        enableSeparateOrderMinimums()
        stubShipments(
            aboveMinimumTotal = moneyOf(8_888L, USD),
            aboveMinimumInStockTotal = moneyOf(4_444L, USD),
        )

        val totals = calculateTotals(listOf(cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L)))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(8_888L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(4_444L, USD))
    }

    @Test
    fun `opted-in brand cart has zero available to ship when the in-stock shipment is below minimum`() {
        enableSeparateOrderMinimums()
        stubShipments(
            aboveMinimumTotal = moneyOf(0L, USD),
            aboveMinimumInStockTotal = moneyOf(0L, USD),
        )

        val totals = calculateTotals(listOf(cartItem(shippableProductToken, priceCents = 500L)))

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(0L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `opted-in brand cart has zero available to ship when every shipment is a preorder`() {
        val item = cartItem(preorderProductToken, priceCents = 500L)
        enableSeparateOrderMinimums()
        every { preorderInfoProvider.getPreorderInfoMap(any(), any(), any()) } returns mapOf(
            item.token to PreorderInfo(
                isPreorder = true,
                expectedShipWindow = ShippingWindow(start = DateTime.parse("2027-06-01T00:00:00Z"), durationDays = 7),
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
    fun `Faire Source launch-benefit carts use the whole-brand-cart total even when grouping is per-ship-date`() {
        enableSeparateOrderMinimums()

        val totals = calculateTotals(
            items = listOf(
                cartItem(shippableProductToken, quantity = 2L, priceCents = 1_000L),
                cartItem(preorderProductToken, quantity = 3L, priceCents = 500L),
            ),
            fbfBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )

        assertThat(totals.cartItemsTotal).isEqualTo(moneyOf(3_500L, USD))
        assertThat(totals.cartItemsAvailableToShipTotal).isEqualTo(moneyOf(2_000L, USD))
    }

    private fun selection(promo: BrandPromo?) = AppliedBrandPromoAndSelectionSubtotalUSD(
        appliedBrandPromoCollection = promoCollection,
        appliedBrandPromo = promo,
        subTotalToSelectBrandPromoInUSD = moneyOf(0L, USD),
        subTotalApplicableForDiscountInUSD = moneyOf(0L, USD),
    )

    private fun cartItem(
        productToken: Token<PRODUCT>,
        itemBrandToken: Token<BRAND> = brandToken,
        quantity: Long = 1L,
        priceCents: Long = 1_000L,
    ) = LeanCartItem(
        token = Token.generate<CART_ITEM>(),
        brandToken = itemBrandToken,
        productToken = productToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productCollectionToken = null,
        taxDetailTokens = listOf(),
        price = moneyOf(priceCents, USD),
        retailPrice = moneyOf(priceCents, USD),
        testerPrice = moneyOf(0L, USD),
        includesTester = false,
        quantity = quantity,
        savedForLater = false,
        addedToCartAt = DateTime.parse("2026-01-01T00:00:00Z"),
        updatedAt = DateTime.parse("2026-01-01T00:00:00Z"),
    )

    private fun cart(
        items: List<LeanCartItem>,
        fbfBenefitsType: FulfilledByFaireBenefitsType? = null,
    ) = LeanCart(
        token = Token.generate<CART>(),
        active = true,
        createdAt = DateTime.parse("2026-01-01T00:00:00Z"),
        requestedShipDates = mapOf(),
        brandTokenToBrandCarts = if (fbfBenefitsType == null) {
            mapOf()
        } else {
            mapOf(
                brandToken to LeanBrandCart(
                    token = Token.generate<BRAND_CART>(),
                    brandToken = brandToken,
                    lastItemAddedAt = null,
                    lastUpdatedByRetailerAt = DateTime.parse("2026-01-01T00:00:00Z"),
                    fbfBenefitsType = fbfBenefitsType,
                ),
            )
        },
        items = items,
        retailerToken = retailerToken,
        isForPurchaseOrder = false,
        version = 1L,
    )

    private fun calculateTotals(
        items: List<LeanCartItem>,
        fbfBenefitsType: FulfilledByFaireBenefitsType? = null,
    ) = calculator.calculateBrandCartTotals(
        retailer = retailer,
        cart = cart(items, fbfBenefitsType),
        brandToken = brandToken.id,
        currency = USD,
    )

    private fun selectAppliedPromo(items: List<LeanCartItem>): BrandPromo? {
        return calculator.selectAppliedBrandPromo(
            retailerToken = retailerToken,
            promoCollection = promoCollection,
            totals = calculateTotals(items),
        )
    }

    private fun enableSeparateOrderMinimums(grouping: PreorderMinimumGrouping = PER_SHIP_DATE) {
        every { preorderMinimumGroupingLoader.load(setOf(brandToken)) } returns mapOf(brandToken to grouping)
        every { preorderInfoProvider.getPreorderInfoMap(any(), any(), any()) } returns mapOf()
    }

    private fun stubShipments(aboveMinimumTotal: FaireMoney, aboveMinimumInStockTotal: FaireMoney) {
        val shipments = mockk<BrandCartShipments>()
        every { shipments.aboveMinimumTotal } returns aboveMinimumTotal
        every { shipments.aboveMinimumInStockTotal } returns aboveMinimumInStockTotal
        every { brandCartShipmentsCalculator.calculate(any(), any(), any(), any()) } returns shipments
    }
}
