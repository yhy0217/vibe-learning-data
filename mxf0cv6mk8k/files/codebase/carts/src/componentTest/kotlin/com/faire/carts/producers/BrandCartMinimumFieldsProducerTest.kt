package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumOrZeroOf
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val IN_STOCK_IDENTIFIER = "in_stock"
private const val PREORDER_IDENTIFIER = "preorder"
private val MINIMUM = moneyOf(200_00L, USD)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartMinimumFieldsProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    @Inject
    private lateinit var brandCartMinimumFieldsProducer: BrandCartMinimumFieldsProducer

    private val itemPrices = mutableMapOf<Token<CART_ITEM>, CartItemPriceInfo>()

    @Test
    fun `some shipments above minimum feature the earliest one above and total only those`() {
        val preorderItem = preorderItem(subtotal = 250_00L)

        val fields = resolve(inStockItem(subtotal = 150_00L), preorderItem)

        assertThat(fields.featuredShipment?.cartItemTokens).containsExactly(preorderItem.token!!.toToken())
        assertThat(fields.copy(featuredShipment = null)).isEqualTo(
            BrandCartMinimumFields(
                total = moneyOf(250_00L, USD),
                amountBelowMinimum = moneyOf(-50_00L, USD),
                featuredSubtotal = moneyOf(250_00L, USD),
                featuredShipmentGroupIdentifier = PREORDER_IDENTIFIER,
                featuredShipment = null,
            ),
        )
    }

    @Test
    fun `the earliest shipment is featured when it is the one above minimum`() {
        val fields = resolve(inStockItem(subtotal = 250_00L), preorderItem(subtotal = 150_00L))

        assertThat(fields.featuredShipmentGroupIdentifier).isEqualTo(IN_STOCK_IDENTIFIER)
        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(-50_00L, USD))
        assertThat(fields.total).isEqualTo(moneyOf(250_00L, USD))
    }

    @Test
    fun `all shipments under minimum feature the earliest one and total all items`() {
        val inStockItem = inStockItem(subtotal = 150_00L)

        val fields = resolve(inStockItem, preorderItem(subtotal = 100_00L))

        assertThat(fields.featuredShipment?.cartItemTokens).containsExactly(inStockItem.token!!.toToken())
        assertThat(fields.copy(featuredShipment = null)).isEqualTo(
            BrandCartMinimumFields(
                total = moneyOf(250_00L, USD),
                amountBelowMinimum = moneyOf(50_00L, USD),
                featuredSubtotal = moneyOf(150_00L, USD),
                featuredShipmentGroupIdentifier = IN_STOCK_IDENTIFIER,
                featuredShipment = null,
            ),
        )
    }

    @Test
    fun `all shipments above minimum total every item`() {
        val fields = resolve(inStockItem(subtotal = 300_00L), preorderItem(subtotal = 200_00L))

        assertThat(fields.total).isEqualTo(moneyOf(500_00L, USD))
        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(-100_00L, USD))
        assertThat(fields.featuredShipmentGroupIdentifier).isEqualTo(IN_STOCK_IDENTIFIER)
    }

    @Test
    fun `an opted-out brand keeps its brand-level fields`() {
        val brandStats = BrandStatsFixture.create(
            itemTotal = moneyOf(250_00L, USD),
            amountBelowMinimum = moneyOf(-50_00L, USD),
        )

        val fields = produce(brandStats, shipmentGroups = listOf())

        assertThat(fields).isEqualTo(
            BrandCartMinimumFields(
                total = moneyOf(250_00L, USD),
                amountBelowMinimum = moneyOf(-50_00L, USD),
                featuredSubtotal = moneyOf(250_00L, USD),
                featuredShipmentGroupIdentifier = null,
                featuredShipment = null,
            ),
        )
    }

    @Test
    fun `fallback shipment groups without identifiers describe the featured shipment with no identifier`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 100_00L)
        val shipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!)),
            ShipmentGroup(cartItemTokens = listOf(preorderItem.token!!)),
        )

        val fields = produce(brandStats(inStockItem, preorderItem), shipmentGroups)

        assertThat(fields.featuredShipment?.cartItemTokens).containsExactly(inStockItem.token!!.toToken())
        assertThat(fields.copy(featuredShipment = null)).isEqualTo(
            BrandCartMinimumFields(
                total = moneyOf(250_00L, USD),
                amountBelowMinimum = moneyOf(-50_00L, USD),
                featuredSubtotal = moneyOf(250_00L, USD),
                featuredShipmentGroupIdentifier = null,
                featuredShipment = null,
            ),
        )
    }

    @Test
    fun `fallback shipment groups stay below minimum when no shipment is above it`() {
        val inStockItem = inStockItem(subtotal = 150_00L)
        val preorderItem = preorderItem(subtotal = 100_00L)
        val shipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!)),
            ShipmentGroup(cartItemTokens = listOf(preorderItem.token!!)),
        )

        val fields = produce(brandStats(inStockItem, preorderItem), shipmentGroups)

        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(50_00L, USD))
        assertThat(fields.featuredShipmentGroupIdentifier).isNull()
    }

    @Test
    fun `a single shipment without an identifier keeps the brand-level fields`() {
        val inStockItem = inStockItem(subtotal = 150_00L)
        val shipmentGroups = listOf(ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!)))

        val fields = produce(brandStats(inStockItem), shipmentGroups)

        assertThat(fields.copy(featuredShipment = null)).isEqualTo(
            BrandCartMinimumFields(
                total = moneyOf(150_00L, USD),
                amountBelowMinimum = moneyOf(50_00L, USD),
                featuredSubtotal = moneyOf(150_00L, USD),
                featuredShipmentGroupIdentifier = null,
                featuredShipment = null,
            ),
        )
        assertThat(fields.featuredShipment?.cartItemTokens).containsExactly(inStockItem.token!!.toToken())
    }

    @Test
    fun `a shipment group spanning several shipments gets no featured identifier`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 100_00L)
        val shipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!, preorderItem.token!!), identifier = IN_STOCK_IDENTIFIER),
        )

        val fields = produce(brandStats(inStockItem, preorderItem), shipmentGroups)

        assertThat(fields.featuredShipmentGroupIdentifier).isNull()
        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(-50_00L, USD))
    }

    @Test
    fun `an edit features the edited shipment over the one above minimum`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 150_00L)

        val fields = resolve(inStockItem, preorderItem, editedCartItemTokens = setOf(preorderItem.token!!.toToken()))

        assertThat(fields.featuredShipmentGroupIdentifier).isEqualTo(PREORDER_IDENTIFIER)
        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(50_00L, USD))
        assertThat(fields.featuredShipment?.cartItemTokens).containsExactly(preorderItem.token!!.toToken())
    }

    @Test
    fun `a fresh load in a visit features the remembered shipment over the one above minimum`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 150_00L)

        val fields = resolve(inStockItem, preorderItem, visitCartItemToken = preorderItem.token!!.toToken())

        assertThat(fields.featuredShipmentGroupIdentifier).isEqualTo(PREORDER_IDENTIFIER)
        assertThat(fields.amountBelowMinimum).isEqualTo(moneyOf(50_00L, USD))
    }

    private fun resolve(
        inStockItem: CartItem,
        preorderItem: CartItem,
        editedCartItemTokens: Set<Token<CART_ITEM>> = setOf(),
        visitCartItemToken: Token<CART_ITEM>? = null,
    ): BrandCartMinimumFields {
        val shipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!), identifier = IN_STOCK_IDENTIFIER),
            ShipmentGroup(cartItemTokens = listOf(preorderItem.token!!), identifier = PREORDER_IDENTIFIER),
        )
        return produce(brandStats(inStockItem, preorderItem), shipmentGroups, editedCartItemTokens, visitCartItemToken)
    }

    private fun produce(
        brandStats: BrandStats,
        shipmentGroups: List<ShipmentGroup>,
        editedCartItemTokens: Set<Token<CART_ITEM>> = setOf(),
        visitCartItemToken: Token<CART_ITEM>? = null,
    ): BrandCartMinimumFields {
        return brandCartMinimumFieldsProducer.produces(
            brandStatsByBrandToken = mapOf(brandStats.brandToken to brandStats),
            shipmentGroupsByBrandToken = mapOf(brandStats.brandToken to shipmentGroups),
            editedCartItemTokens = editedCartItemTokens,
            editedShipmentKeysByBrand = mapOf(),
            visitFeaturedCartItems = VisitFeaturedCartItems(
                listOfNotNull(visitCartItemToken).associateBy { brandStats.brandToken },
            ),
        ).getValue(brandStats.brandToken)
    }

    private fun brandStats(vararg cartItems: CartItem): BrandStats {
        val itemTotal = cartItems.map { itemPrices.getValue(it.token!!.toToken()).discountedTotalItemPrice }.sumOrZeroOf(USD)
        return BrandStatsFixture.create(
            minimumAmount = MINIMUM,
            itemTotal = itemTotal,
            amountBelowMinimum = MINIMUM - itemTotal,
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = cartItems.toList(),
                itemPrices = itemPrices,
                minimumAmount = MINIMUM,
                currency = USD,
            ),
        )
    }

    private fun inStockItem(subtotal: Long): CartItem {
        return CartItemFixture.create().withPrice(subtotal)
    }

    private fun preorderItem(subtotal: Long): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        ).withPrice(subtotal)
    }

    private fun CartItem.withPrice(subtotal: Long): CartItem {
        itemPrices[token!!.toToken()] = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(subtotal, USD),
            discountedTotalItemPrice = moneyOf(subtotal, USD),
        )
        return this
    }
}
