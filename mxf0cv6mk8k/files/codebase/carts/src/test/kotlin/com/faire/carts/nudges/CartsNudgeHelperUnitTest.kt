package com.faire.carts.nudges

import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.producers.ShipmentLabelFormatter
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.carts.v2.VisitFeaturedCartItemCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CartsNudgeHelperUnitTest {
    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()
    private val retailer = CartRetailerFixture.create()

    private val cartBrandStatsCalculator = mockk<CartBrandStatsCalculator>(relaxed = true)
    private val brandProductPromoPriceCalculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>()
    private val brandMinimums = mockk<BrandMinimums>(relaxed = true)
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val brandPromoPriceCalculator = mockk<BrandProductPromoPriceCalculator>(relaxed = true)
    private val cartItemGroupKeyFactory = mockk<CartItemGroupKeyFactory>(relaxed = true)
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader> {
        every { load(any(), any()) } answers { firstArg<Collection<Token<BRAND>>>().associateWith { WITH_ATS_ORDERS } }
    }
    private val visitFeaturedCartItemCache = mockk<VisitFeaturedCartItemCache>()
    private val sessionData = mockk<SessionData>()

    private val cartsNudgeHelper = CartsNudgeHelper(
        cartBrandStatsCalculator = cartBrandStatsCalculator,
        preorderMinimumGroupingLoader = preorderMinimumGroupingLoader,
        brandProductPromoPriceCalculatorFactory = brandProductPromoPriceCalculatorFactory,
        brandMinimums = brandMinimums,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
        cartItemGroupKeyFactory = cartItemGroupKeyFactory,
        nudgeShipmentResolver = NudgeShipmentResolver(ShipmentLabelFormatter(FakeEnglishStringTranslator())),
        visitFeaturedCartItemCache = visitFeaturedCartItemCache,
    )

    @BeforeEach
    fun setUpLogCapture() {
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestInfoAppender.reset()
    }

    @Test
    fun `getFaireSourceCartNudgeInfo returns null when fewer than two brand tokens`() {
        val cartItem = cartItemForBrand(brandToken1)
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItem),
            brandCarts = listOf(BrandCartFixture.create(brandToken = brandToken1)),
        )

        val result = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = setOf(brandToken1),
            cartData = cartData,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getFaireSourceCartNudgeInfo returns null when cart items are empty`() {
        val cartData = faireSourceCartData(
            cartItems = listOf(),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )

        val result = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2),
            cartData = cartData,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getFaireSourceCartNudgeInfo returns null when a brand token is missing from cart data`() {
        val cartItem = cartItemForBrand(brandToken1)
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItem),
            brands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1)),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )

        val result = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2),
            cartData = cartData,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getFaireSourceCartNudgeInfo returns null when a brand cart is missing`() {
        val cartItem1 = cartItemForBrand(brandToken1)
        val cartItem2 = cartItemForBrand(brandToken2)
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItem1, cartItem2),
            brandCarts = listOf(BrandCartFixture.create(brandToken = brandToken1)),
        )

        val result = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2),
            cartData = cartData,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getCartNudgeInfo passes the brand's loaded grouping to the calculator`() {
        val cartData = cartDataFor(brandToken = brandToken1, cartItems = listOf(cartItemForBrand(brandToken1)))
        val minimumAmounts = mapOf(brandToken1 to moneyOf(50_00L, CurrencyUnit.USD))
        val brandStats = BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(80_00L, CurrencyUnit.USD))

        stubPromoAndCurrency(cartData)
        stubEffectiveBrandMinimums(minimumAmounts)
        every {
            preorderMinimumGroupingLoader.load(listOf(brandToken1), retailer.token)
        } returns mapOf(brandToken1 to PER_SHIP_DATE)
        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = retailer.toBrandMinimumsRetailer(),
                brand = cartData.brands.getValue(brandToken1).toBrandStatsBrand(preorderMinimumGrouping = PER_SHIP_DATE),
                brandCart = cartData.brandCarts.single(),
                productPromoPriceCalculator = brandPromoPriceCalculator,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = minimumAmounts,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns brandStats

        val result = cartsNudgeHelper.getCartNudgeInfo(
            retailer = retailer,
            brandToken = brandToken1,
            cartData = cartData,
            sessionData = sessionData,
        )

        assertThat(result?.brandStats).isEqualTo(brandStats)
    }

    @Test
    fun `getCartNudgeInfo describes only the nudged brand's cart when the brand has no shipments`() {
        val brandCartItems = listOf(cartItemForBrand(brandToken1), cartItemForBrand(brandToken1))
        val otherBrandItem = cartItemForBrand(brandToken2)
        val cartData = faireSourceCartData(
            cartItems = brandCartItems + otherBrandItem,
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1, items = brandCartItems),
                BrandCartFixture.create(brandToken = brandToken2, items = listOf(otherBrandItem)),
            ),
        )
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken1,
            itemTotal = moneyOf(80_00L, CurrencyUnit.USD),
            amountBelowMinimum = moneyOf(20_00L, CurrencyUnit.USD),
        )
        stubPromoAndCurrency(cartData)
        every {
            cartBrandStatsCalculator.getBrandStats(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns brandStats

        val result = cartsNudgeHelper.getCartNudgeInfo(
            retailer = retailer,
            brandToken = brandToken1,
            cartData = cartData,
            sessionData = sessionData,
        )

        assertThat(result?.brandCartSize).isEqualTo(2)
        assertThat(result?.shipment).isEqualTo(
            NudgeShipmentResolver.NudgeShipment(
                total = moneyOf(80_00L, CurrencyUnit.USD),
                amountBelowMinimum = moneyOf(20_00L, CurrencyUnit.USD),
                checkoutTotal = moneyOf(80_00L, CurrencyUnit.USD),
                cartItems = brandCartItems,
                label = null,
            ),
        )
    }

    @Test
    fun `getFaireSourceCartNudgeInfo batches stats across constituent brand carts`() {
        val cartItem1 = cartItemForBrand(brandToken = brandToken1, quantity = 2L)
        val cartItem2 = cartItemForBrand(brandToken = brandToken2, quantity = 3L)
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItem1, cartItem2),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )

        val brandMinimumsRetailer = retailer.toBrandMinimumsRetailer()
        val expectedMinimumAmounts = mapOf(
            brandToken1 to moneyOf(50_00L, CurrencyUnit.USD),
            brandToken2 to moneyOf(75_00L, CurrencyUnit.USD),
        )

        stubPromoAndCurrency(cartData)
        stubEffectiveBrandMinimums(expectedMinimumAmounts)
        every {
            preorderMinimumGroupingLoader.load(setOf(brandToken1, brandToken2), retailer.token)
        } returns mapOf(brandToken1 to PER_SHIP_DATE, brandToken2 to WITH_ATS_ORDERS)
        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartData.brands.getValue(brandToken1).toBrandStatsBrand(preorderMinimumGrouping = PER_SHIP_DATE),
                brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken1 },
                productPromoPriceCalculator = brandPromoPriceCalculator,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = expectedMinimumAmounts,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns BrandStatsFixture.create(
            brandToken = brandToken1,
            itemTotal = moneyOf(100_00L, CurrencyUnit.USD),
        )
        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartData.brands.getValue(brandToken2).toBrandStatsBrand(preorderMinimumGrouping = WITH_ATS_ORDERS),
                brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken2 },
                productPromoPriceCalculator = brandPromoPriceCalculator,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = expectedMinimumAmounts,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns BrandStatsFixture.create(
            brandToken = brandToken2,
            itemTotal = moneyOf(60_00L, CurrencyUnit.USD),
        )

        val result = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2),
            cartData = cartData,
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(total).isEqualToUSD(160_00L)
            assertThat(cartSize).isEqualTo(2)
            assertThat(brandStatsByBrandToken.keys).containsExactlyInAnyOrder(brandToken1, brandToken2)
            assertThat(brandStatsByBrandToken.getValue(brandToken1).itemTotal).isEqualToUSD(100_00L)
            assertThat(brandStatsByBrandToken.getValue(brandToken2).itemTotal).isEqualToUSD(60_00L)
            assertThat(currencyUnit).isEqualTo(CurrencyUnit.USD)
        }
    }

    @Test
    fun `getBrandStatsByBrandToken batches stats across brand carts`() {
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItemForBrand(brandToken1), cartItemForBrand(brandToken2)),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )
        val minimumAmounts = mapOf(
            brandToken1 to moneyOf(50_00L, CurrencyUnit.USD),
            brandToken2 to moneyOf(75_00L, CurrencyUnit.USD),
        )
        val brandStatsByBrandToken = listOf(brandToken1, brandToken2).associateWith { brandToken ->
            BrandStatsWithItemBreakdown(
                brandStats = BrandStatsFixture.create(brandToken = brandToken),
                itemsToTotal = mapOf(),
            )
        }

        val preorderMinimumGroupings = mapOf(brandToken1 to WITH_ATS_ORDERS, brandToken2 to PER_SHIP_DATE)

        stubPromoAndCurrency(cartData)
        stubEffectiveBrandMinimums(minimumAmounts)
        every {
            preorderMinimumGroupingLoader.load(listOf(brandToken1, brandToken2), retailer.token)
        } returns preorderMinimumGroupings
        for ((brandToken, brandStats) in brandStatsByBrandToken) {
            every {
                cartBrandStatsCalculator.getBrandStatsWithItemBreakdown(
                    retailer = retailer.toBrandMinimumsRetailer(),
                    brand = cartData.brands.getValue(brandToken)
                        .toBrandStatsBrand(preorderMinimumGrouping = preorderMinimumGroupings.getValue(brandToken)),
                    brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken },
                    productPromoPriceCalculator = brandPromoPriceCalculator,
                    currency = CurrencyUnit.USD,
                    minimumAmountByBrandToken = minimumAmounts,
                    blockedBrands = setOf(),
                    brandRestrictions = setOf(),
                )
            } returns brandStats
        }

        val result = cartsNudgeHelper.getBrandStatsByBrandToken(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2),
            cartData = cartData,
        )

        assertThat(result).isEqualTo(brandStatsByBrandToken)
    }

    @Test
    fun `getBrandStatsByBrandToken skips a brand missing from cart data and keeps the others`() {
        val brandToken3 = Token.generate<BRAND>()
        val cartItem1 = cartItemForBrand(brandToken1)
        val cartItem2 = cartItemForBrand(brandToken2)
        val cartData = faireSourceCartData(
            cartItems = listOf(cartItem1, cartItem2),
            brands = mapOf(
                brandToken1 to CartBrandFixture.create(token = brandToken1),
                brandToken3 to CartBrandFixture.create(token = brandToken3),
            ),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )
        val brandStats1 = BrandStatsWithItemBreakdown(
            brandStats = BrandStatsFixture.create(brandToken = brandToken1),
            itemsToTotal = mapOf(),
        )
        stubPromoAndCurrency(cartData)
        every {
            cartBrandStatsCalculator.getBrandStatsWithItemBreakdown(
                retailer = any(),
                brand = match { it.token == brandToken1 },
                brandCart = any(),
                productPromoPriceCalculator = any(),
                currency = any(),
                minimumAmountByBrandToken = any(),
                blockedBrands = any(),
                brandRestrictions = any(),
            )
        } returns brandStats1

        val result = cartsNudgeHelper.getBrandStatsByBrandToken(
            retailer = retailer,
            brandTokens = setOf(brandToken1, brandToken2, brandToken3),
            cartData = cartData,
        )

        assertThat(result).isEqualTo(mapOf(brandToken1 to brandStats1))
        assertThat(TestInfoAppender.takeLastMessageContaining("Cart data missing for nudge")).isNotNull()
    }

    @Test
    fun `getBrandStatsByBrandToken returns empty when cart data is missing`() {
        val emptyCartData = faireSourceCartData(cartItems = listOf(), brandCarts = listOf(), brands = mapOf())

        val result = cartsNudgeHelper.getBrandStatsByBrandToken(
            retailer = retailer,
            brandTokens = setOf(brandToken1),
            cartData = emptyCartData,
        )

        assertThat(result).isEmpty()
        assertThat(TestInfoAppender.takeLastMessageContaining("Cart data missing for nudge")).isNotNull()
    }

    @Test
    fun `getBrandCartSize counts the chosen brand only`() {
        val cartData = faireSourceCartData(
            cartItems = listOf(
                cartItemForBrand(brandToken1),
                cartItemForBrand(brandToken1),
                cartItemForBrand(brandToken2),
                cartItemForBrand(brandToken2),
                cartItemForBrand(brandToken2),
            ),
            brandCarts = listOf(
                BrandCartFixture.create(brandToken = brandToken1),
                BrandCartFixture.create(brandToken = brandToken2),
            ),
        )

        assertThat(cartsNudgeHelper.getBrandCartSize(brandToken = brandToken1, cartData = cartData)).isEqualTo(2)
        assertThat(cartsNudgeHelper.getBrandCartSize(brandToken = brandToken2, cartData = cartData)).isEqualTo(3)
    }

    @Test
    fun `getBrandCartSize counts each distinct prepack once`() {
        val brandToken = Token.generate<BRAND>()
        val prepackToken1 = Token.generate<PREPACK>()
        val prepackToken2 = Token.generate<PREPACK>()
        val cartItems = listOf(
            CartItemFixture.create(brandToken = brandToken, productCollectionToken = prepackToken1),
            CartItemFixture.create(brandToken = brandToken, productCollectionToken = prepackToken1),
            CartItemFixture.create(brandToken = brandToken, productCollectionToken = prepackToken2),
        )
        val cartData = cartDataFor(brandToken, cartItems)

        assertThat(cartsNudgeHelper.getBrandCartSize(brandToken = brandToken, cartData = cartData)).isEqualTo(2)
    }

    @Test
    fun `getBrandCartSize groups open sizing items by resolved style key`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val smallOptionToken1 = Token.generate<PRODUCT_OPTION>()
        val smallOptionToken2 = Token.generate<PRODUCT_OPTION>()
        val largeOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartItems = listOf(
            CartItemFixture.create(brandToken = brandToken, productToken = productToken, productOptionToken = smallOptionToken1),
            CartItemFixture.create(brandToken = brandToken, productToken = productToken, productOptionToken = smallOptionToken2),
            CartItemFixture.create(brandToken = brandToken, productToken = productToken, productOptionToken = largeOptionToken),
        )
        val products = mapOf(
            productToken to CartProductForCartRetrievalFixture.create(
                token = productToken,
                brandToken = brandToken,
                isOpenSizing = true,
            ),
        )
        val productOptions = listOf(smallOptionToken1, smallOptionToken2, largeOptionToken).associateWith { token ->
            CartProductOptionForCartRetrievalFixture.create(token = token, brandToken = brandToken)
        }
        val cartData = cartDataFor(brandToken, cartItems, products, productOptions)
        every { cartItemGroupKeyFactory.styleKeysForRetrieval(any()) } returns mapOf(
            smallOptionToken1 to "small",
            smallOptionToken2 to "small",
            largeOptionToken to "large",
        )

        assertThat(cartsNudgeHelper.getBrandCartSize(brandToken = brandToken, cartData = cartData)).isEqualTo(2)
    }

    private fun stubPromoAndCurrency(cartData: CartDataWithCartProduct) {
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.USD
        every {
            brandProductPromoPriceCalculatorFactory.createForProducts(
                products = cartData.cartItems.mapToSet { ProductData.fromCartItem(it) },
                retailerToken = retailer.token,
            )
        } returns brandPromoPriceCalculator
    }

    private fun stubEffectiveBrandMinimums(minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney>) {
        every {
            brandMinimums.getEffectiveBrandMinimums(
                retailer = retailer.toBrandMinimumsRetailer(),
                brands = match { brands -> brands.mapToSet { it.token } == minimumAmountByBrandToken.keys },
                currencyUnit = CurrencyUnit.USD,
            )
        } returns minimumAmountByBrandToken
    }

    private fun cartDataFor(
        brandToken: Token<BRAND>,
        cartItems: List<CartItem>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = cartItems.associate { cartItem ->
            val productToken = cartItem.productToken!!.toToken<PRODUCT>()
            productToken to CartProductForCartRetrievalFixture.create(token = productToken, brandToken = brandToken)
        },
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> = cartItems.associate { cartItem ->
            val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
            productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                token = productOptionToken,
                brandToken = brandToken,
            )
        },
    ): CartDataWithCartProduct {
        return CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = cartItems,
            brandCarts = listOf(BrandCartFixture.create(brandToken = brandToken, items = cartItems)),
            brands = mapOf(brandToken to CartBrandFixture.create(token = brandToken)),
            products = products,
            productOptions = productOptions,
        )
    }

    private fun cartItemForBrand(
        brandToken: Token<BRAND>,
        quantity: Long = 2L,
    ) = CartItemFixture.create(brandToken = brandToken, quantity = quantity)

    private fun faireSourceCartData(
        cartItems: List<CartItem>,
        brandCarts: List<BrandCart>,
        brands: Map<Token<BRAND>, CartBrand> = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1),
            brandToken2 to CartBrandFixture.create(token = brandToken2),
        ),
    ): CartDataWithCartProduct {
        val products = cartItems.associate { cartItem ->
            val productToken = cartItem.productToken!!.toToken<PRODUCT>()
            productToken to CartProductForCartRetrievalFixture.create(
                token = productToken,
                brandToken = cartItem.brandToken!!.toToken(),
            )
        }
        val productOptions = cartItems.associate { cartItem ->
            val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
            productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                token = productOptionToken,
                brandToken = cartItem.brandToken!!.toToken(),
            )
        }

        return CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = cartItems,
            brandCarts = brandCarts,
            brands = brands,
            products = products,
            productOptions = productOptions,
        )
    }
}
