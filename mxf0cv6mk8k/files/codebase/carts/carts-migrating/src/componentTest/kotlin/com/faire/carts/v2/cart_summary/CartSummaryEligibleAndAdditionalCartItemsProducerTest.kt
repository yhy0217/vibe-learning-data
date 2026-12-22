package com.faire.carts.v2.cart_summary

import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.Clock
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.settings.BackendTestSettingsModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private val MINIMUM_AMOUNT = moneyOf(100_00L, USD)
private val ABOVE_MINIMUM_PRICE = moneyOf(150_00L, USD)
private val BELOW_MINIMUM_PRICE = moneyOf(50_00L, USD)

@TagProductArea(ProductArea.CART)
internal class CartSummaryEligibleAndAdditionalCartItemsProducerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestSessionDataProviderModule(),
            BackendTestSettingsModule(),
        ).build()

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var producer: CartSummaryEligibleAndAdditionalCartItemsProducer

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    @Inject
    private lateinit var clock: Clock

    @Before
    fun setup() {
        sessionDataProvider.setRetailerUser()
    }

    @Test
    fun `produce returns empty lists for empty cart items`() {
        val brandToken = Token.generate<BRAND>()
        val brandStats = mapOf(
            brandToken to createBrandStats(brandToken, BrandCartV2.State.READY_FOR_CHECKOUT),
        )

        val result = producer.produce(
            cartItems = listOf(),
            brandStats = brandStats,
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).isEmpty()
        assertThat(result.additionalCartItems).isEmpty()
    }

    @Test
    fun `produce correctly partitions items by brand checkout readiness`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()

        val cartItem1 = createCartItem(brandToken1)
        val cartItem2 = createCartItem(brandToken2)
        val cartItem3 = createCartItem(brandToken3)

        val brandStats = mapOf(
            brandToken1 to createBrandStats(brandToken1, BrandCartV2.State.READY_FOR_CHECKOUT),
            brandToken2 to createBrandStats(brandToken2, BrandCartV2.State.BELOW_MINIMUM),
            brandToken3 to createBrandStats(brandToken3, BrandCartV2.State.READY_FOR_CHECKOUT),
        )

        val result = producer.produce(
            cartItems = listOf(cartItem1, cartItem2, cartItem3),
            brandStats = brandStats,
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(cartItem1, cartItem3)
        assertThat(result.additionalCartItems).containsExactly(cartItem2)
    }

    @Test
    fun `produce handles multiple cart items from same brand`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val cartItem1a = createCartItem(brandToken1)
        val cartItem1b = createCartItem(brandToken1)
        val cartItem2a = createCartItem(brandToken2)
        val cartItem2b = createCartItem(brandToken2)

        val brandStats = mapOf(
            brandToken1 to createBrandStats(brandToken1, BrandCartV2.State.READY_FOR_CHECKOUT),
            brandToken2 to createBrandStats(brandToken2, BrandCartV2.State.BELOW_MINIMUM),
        )

        val result = producer.produce(
            cartItems = listOf(cartItem1a, cartItem1b, cartItem2a, cartItem2b),
            brandStats = brandStats,
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(cartItem1a, cartItem1b)
        assertThat(result.additionalCartItems).containsExactlyInAnyOrder(cartItem2a, cartItem2b)
    }

    @Test
    fun `produce handles empty brand stats`() {
        val brandToken = Token.generate<BRAND>()
        val cartItem = createCartItem(brandToken)

        val result = producer.produce(
            cartItems = listOf(cartItem),
            brandStats = mapOf(),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).isEmpty()
        assertThat(result.additionalCartItems).containsExactly(cartItem)
    }

    @Test
    fun `produce includes below minimum brands as eligible for Faire Source cart`() {
        sessionDataProvider.setRetailerUser()

        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()

        val cartItem1 = createCartItem(brandToken1)
        val cartItem2 = createCartItem(brandToken2)
        val cartItem3 = createCartItem(brandToken3)

        val brandStats = mapOf(
            brandToken1 to createBrandStats(brandToken1, BrandCartV2.State.READY_FOR_CHECKOUT),
            brandToken2 to createBrandStats(brandToken2, BrandCartV2.State.BELOW_MINIMUM),
            brandToken3 to createBrandStats(brandToken3, BrandCartV2.State.ABOVE_MAXIMUM),
        )

        val result = producer.produce(
            cartItems = listOf(cartItem1, cartItem2, cartItem3),
            brandStats = brandStats,
            isFaireSourceCart = true,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(cartItem1, cartItem2)
        assertThat(result.additionalCartItems).containsExactly(cartItem3)
    }

    @Test
    fun `produce keeps every ready item when shipments are unset`() {
        val brandToken = Token.generate<BRAND>()
        val aboveMinimumItem = createCartItem(brandToken)
        val belowMinimumItem = createCartItem(brandToken)

        val result = producer.produce(
            cartItems = listOf(aboveMinimumItem, belowMinimumItem),
            brandStats = mapOf(
                brandToken to createBrandStats(brandToken, BrandCartV2.State.READY_FOR_CHECKOUT),
            ),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(aboveMinimumItem, belowMinimumItem)
        assertThat(result.additionalCartItems).isEmpty()
    }

    @Test
    fun `produce keeps only above-minimum shipment items for a ready brand`() {
        val brandToken = Token.generate<BRAND>()
        val aboveMinimumItem = createCartItem(brandToken)
        val belowMinimumItem = createCartItem(brandToken, preordered = true)

        val result = producer.produce(
            cartItems = listOf(aboveMinimumItem, belowMinimumItem),
            brandStats = mapOf(
                brandToken to createBrandStats(
                    brandToken = brandToken,
                    brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
                    shipments = calculateShipments(aboveMinimumItem to ABOVE_MINIMUM_PRICE, belowMinimumItem to BELOW_MINIMUM_PRICE),
                ),
            ),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactly(aboveMinimumItem)
        assertThat(result.additionalCartItems).isEmpty()
    }

    @Test
    fun `produce keeps the input order of eligible items across interleaved brands`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brand1InStockItem = createCartItem(brandToken1)
        val brand2Item = createCartItem(brandToken2)
        val brand1PreorderItem = createCartItem(brandToken1, preordered = true)
        val brand1SecondInStockItem = createCartItem(brandToken1)

        val result = producer.produce(
            cartItems = listOf(brand1InStockItem, brand2Item, brand1PreorderItem, brand1SecondInStockItem),
            brandStats = mapOf(
                brandToken1 to createBrandStats(
                    brandToken = brandToken1,
                    brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
                    shipments = calculateShipments(
                        brand1InStockItem to ABOVE_MINIMUM_PRICE,
                        brand1PreorderItem to BELOW_MINIMUM_PRICE,
                        brand1SecondInStockItem to ABOVE_MINIMUM_PRICE,
                    ),
                ),
                brandToken2 to createBrandStats(brandToken2, BrandCartV2.State.READY_FOR_CHECKOUT),
            ),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactly(brand1InStockItem, brand2Item, brand1SecondInStockItem)
        assertThat(result.additionalCartItems).isEmpty()
    }

    @Test
    fun `produce keeps every item when every shipment is above minimum`() {
        val brandToken = Token.generate<BRAND>()
        val inStockItem = createCartItem(brandToken)
        val preorderItem = createCartItem(brandToken, preordered = true)

        val result = producer.produce(
            cartItems = listOf(inStockItem, preorderItem),
            brandStats = mapOf(
                brandToken to createBrandStats(
                    brandToken = brandToken,
                    brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
                    shipments = calculateShipments(inStockItem to ABOVE_MINIMUM_PRICE, preorderItem to ABOVE_MINIMUM_PRICE),
                ),
            ),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(inStockItem, preorderItem)
        assertThat(result.additionalCartItems).isEmpty()
    }

    @Test
    fun `produce puts below-minimum brands in additional via the state partition`() {
        val brandToken = Token.generate<BRAND>()
        val inStockItem = createCartItem(brandToken)
        val preorderItem = createCartItem(brandToken, preordered = true)

        val result = producer.produce(
            cartItems = listOf(inStockItem, preorderItem),
            brandStats = mapOf(
                brandToken to createBrandStats(
                    brandToken = brandToken,
                    brandState = BrandCartV2.State.BELOW_MINIMUM,
                    shipments = calculateShipments(inStockItem to BELOW_MINIMUM_PRICE, preorderItem to BELOW_MINIMUM_PRICE),
                ),
            ),
            isFaireSourceCart = false,
        )

        assertThat(result.eligibleCartItems).isEmpty()
        assertThat(result.additionalCartItems).containsExactlyInAnyOrder(inStockItem, preorderItem)
    }

    @Test
    fun `produce keeps every under-minimum item eligible for Faire Source carts`() {
        val brandToken = Token.generate<BRAND>()
        val inStockItem = createCartItem(brandToken)
        val preorderItem = createCartItem(brandToken, preordered = true)

        val result = producer.produce(
            cartItems = listOf(inStockItem, preorderItem),
            brandStats = mapOf(
                brandToken to createBrandStats(
                    brandToken = brandToken,
                    brandState = BrandCartV2.State.BELOW_MINIMUM,
                    shipments = calculateShipments(inStockItem to BELOW_MINIMUM_PRICE, preorderItem to BELOW_MINIMUM_PRICE),
                ),
            ),
            isFaireSourceCart = true,
        )

        assertThat(result.eligibleCartItems).containsExactlyInAnyOrder(inStockItem, preorderItem)
        assertThat(result.additionalCartItems).isEmpty()
    }

    private fun createCartItem(brandToken: Token<BRAND>, preordered: Boolean = false): CartItem {
        return CartItem(
            token = Token.generate<CART_ITEM>().id,
            brandToken = brandToken.id,
            quantity = 1,
            totalPrice = FaireMoney(amountCents = 5000L, currency = "USD"),
            preordered = preordered,
            expectedShipDate = if (preordered) clock.currentDateTime().plusDays(30).millis else null,
            expectedShipWindowDays = if (preordered) 0L else null,
        )
    }

    private fun calculateShipments(vararg itemPrices: Pair<CartItem, FaireMoney>): BrandCartShipments {
        return brandCartShipmentsCalculator.calculate(
            cartItems = itemPrices.map { it.first },
            itemPrices = itemPrices.associate { (cartItem, price) ->
                cartItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                    originalTotalItemPrice = price,
                    discountedTotalItemPrice = price,
                )
            },
            minimumAmount = MINIMUM_AMOUNT,
            currency = USD,
        )
    }

    private fun createBrandStats(
        brandToken: Token<BRAND>,
        brandState: BrandCartV2.State,
        shipments: BrandCartShipments? = null,
    ): BrandStats {
        return BrandStats(
            brandToken = brandToken,
            brandName = "Test Brand",
            minimumAmount = MINIMUM_AMOUNT,
            maximumAmount = moneyOf(1000_00L, "USD"),
            availableToShipTotal = moneyOf(50_00L, "USD"),
            itemTotal = moneyOf(75_00L, "USD"),
            originalItemTotal = moneyOf(80_00L, "USD"),
            amountBelowMinimum = moneyOf(25_00L, "USD"),
            amountOverMaximum = moneyOf(0L, "USD"),
            brandState = brandState,
            shipments = shipments,
        )
    }
}
