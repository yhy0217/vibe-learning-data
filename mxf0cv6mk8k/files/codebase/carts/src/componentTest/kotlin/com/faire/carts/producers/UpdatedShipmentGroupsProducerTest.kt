package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandCartsByBrandTokensParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.carts.v2.PreorderShipmentConsolidation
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
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private const val IN_STOCK_IDENTIFIER = "in_stock"
private const val PREORDER_IDENTIFIER = "preorder"
private val MINIMUM = moneyOf(200_00L, USD)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class UpdatedShipmentGroupsProducerTest {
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

    @Inject
    private lateinit var updatedShipmentGroupsProducer: UpdatedShipmentGroupsProducer

    private val itemPrices = mutableMapOf<Token<CART_ITEM>, CartItemPriceInfo>()

    @Test
    fun `an add that takes the edited shipment over the minimum just reached it`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 210_00L)

        val updated = produce(inStockItem, preorderItem, mapOf(preorderItem.token() to moneyOf(30_00L, USD)))

        assertThat(updated?.shipmentGroup?.identifier).isEqualTo(PREORDER_IDENTIFIER)
        assertThat(updated?.justReachedMinimum).isTrue()
    }

    @Test
    fun `an add to a shipment already above the minimum did not just reach it`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 100_00L)

        val updated = produce(inStockItem, preorderItem, mapOf(inStockItem.token() to moneyOf(30_00L, USD)))

        assertThat(updated?.shipmentGroup?.identifier).isEqualTo(IN_STOCK_IDENTIFIER)
        assertThat(updated?.justReachedMinimum).isFalse()
    }

    @Test
    fun `only the edited shipment's amount counts toward just reaching its minimum`() {
        val inStockItem = inStockItem(subtotal = 120_00L)
        val preorderItem = preorderItem(subtotal = 210_00L)

        val updated = produce(
            inStockItem,
            preorderItem,
            mapOf(inStockItem.token() to moneyOf(120_00L, USD), preorderItem.token() to moneyOf(5_00L, USD)),
        )

        assertThat(updated?.shipmentGroup?.identifier).isEqualTo(PREORDER_IDENTIFIER)
        assertThat(updated?.justReachedMinimum).isFalse()
    }

    @Test
    fun `an edit whose items left every shipment returns the fresh-load shipment`() {
        val inStockItem = inStockItem(subtotal = 150_00L)
        val preorderItem = preorderItem(subtotal = 250_00L)

        val updated = produce(inStockItem, preorderItem, mapOf(Token.generate<CART_ITEM>() to moneyOf(-40_00L, USD)))

        assertThat(updated?.shipmentGroup?.identifier).isEqualTo(PREORDER_IDENTIFIER)
        assertThat(updated?.justReachedMinimum).isFalse()
    }

    @Test
    fun `legacy shipment groups without identifiers still report the edited shipment just reached its minimum`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 210_00L)
        val legacyShipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!)),
            ShipmentGroup(cartItemTokens = listOf(preorderItem.token!!)),
        )

        val updated = produce(
            brandStats(inStockItem, preorderItem),
            shipmentGroups = legacyShipmentGroups,
            amountAddedByCartItem = mapOf(preorderItem.token() to moneyOf(30_00L, USD)),
        )

        assertThat(updated?.shipmentGroup).isNull()
        assertThat(updated?.justReachedMinimum).isTrue()
    }

    @Test
    fun `an opted-out brand has no updated shipment`() {
        val brandStats = BrandStatsFixture.create(itemTotal = moneyOf(250_00L, USD))

        val updated = produce(
            brandStats,
            shipmentGroups = listOf(),
            amountAddedByCartItem = mapOf(Token.generate<CART_ITEM>() to moneyOf(30_00L, USD)),
        )

        assertThat(updated).isNull()
    }

    @Test
    fun `a fetch that is not after a cart update has no updated shipment`() {
        val inStockItem = inStockItem(subtotal = 250_00L)
        val preorderItem = preorderItem(subtotal = 210_00L)

        val updated = produce(
            inStockItem,
            preorderItem,
            amountAddedByCartItem = mapOf(preorderItem.token() to moneyOf(30_00L, USD)),
            retrievalParams = BrandCartsByBrandTokensParams(setOf()),
        )

        assertThat(updated).isNull()
    }

    @Test
    fun `a preorder merged into the in-stock shipment lists both shipment keys as featured`() {
        val inStockItem = inStockItem(subtotal = 150_00L)
        val preorderItem = preorderItem(subtotal = 100_00L)

        val updated = produce(
            brandStats(inStockItem, preorderItem, preorderConsolidation = MergeEveryPreorderIntoInStock),
            shipmentGroups = listOf(
                ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!, preorderItem.token!!), identifier = IN_STOCK_IDENTIFIER),
            ),
            amountAddedByCartItem = mapOf(preorderItem.token() to moneyOf(30_00L, USD)),
        )

        assertThat(updated?.shipmentGroup?.identifier).isEqualTo(IN_STOCK_IDENTIFIER)
        assertThat(updated?.featuredShipmentKeys).containsExactlyInAnyOrder(
            BrandCartShipmentKey(isPreorder = false, shipDate = null),
            brandCartShipmentsCalculator.shipmentKey(
                isPreorder = true,
                expectedShipDate = preorderItem.expectedShipDate,
                expectedShipWindowDays = preorderItem.expectedShipWindowDays,
            ),
        )
    }

    private fun produce(
        inStockItem: CartItem,
        preorderItem: CartItem,
        amountAddedByCartItem: Map<Token<CART_ITEM>, FaireMoney>,
        retrievalParams: BrandCartRetrievalParams = FetchAfterCartUpdateParams(setOf(), amountAddedByCartItem, mapOf()),
    ): UpdatedShipmentGroup? {
        val shipmentGroups = listOf(
            ShipmentGroup(cartItemTokens = listOf(inStockItem.token!!), identifier = IN_STOCK_IDENTIFIER),
            ShipmentGroup(cartItemTokens = listOf(preorderItem.token!!), identifier = PREORDER_IDENTIFIER),
        )
        return produce(brandStats(inStockItem, preorderItem), shipmentGroups, amountAddedByCartItem, retrievalParams)
    }

    private fun produce(
        brandStats: BrandStats,
        shipmentGroups: List<ShipmentGroup>,
        amountAddedByCartItem: Map<Token<CART_ITEM>, FaireMoney>,
        retrievalParams: BrandCartRetrievalParams = FetchAfterCartUpdateParams(setOf(), amountAddedByCartItem, mapOf()),
    ): UpdatedShipmentGroup? {
        val brandStatsByBrandToken = mapOf(brandStats.brandToken to brandStats)
        val shipmentGroupsByBrandToken = mapOf(brandStats.brandToken to shipmentGroups)
        return updatedShipmentGroupsProducer.produces(
            brandStatsByBrandToken = brandStatsByBrandToken,
            shipmentGroupsByBrandToken = shipmentGroupsByBrandToken,
            minimumFieldsByBrandToken = brandCartMinimumFieldsProducer.produces(
                brandStatsByBrandToken = brandStatsByBrandToken,
                shipmentGroupsByBrandToken = shipmentGroupsByBrandToken,
                editedCartItemTokens = amountAddedByCartItem.keys,
                editedShipmentKeysByBrand = mapOf(),
                visitFeaturedCartItems = VisitFeaturedCartItems(mapOf()),
            ),
            validatedGetCartRequest = mockk<ValidatedGetCartRequest> { every { this@mockk.retrievalParams } returns retrievalParams },
        )[brandStats.brandToken]
    }

    private fun brandStats(vararg cartItems: CartItem, preorderConsolidation: PreorderShipmentConsolidation? = null): BrandStats {
        val itemTotal = cartItems.map { itemPrices.getValue(it.token()).discountedTotalItemPrice }.sumOrZeroOf(USD)
        return BrandStatsFixture.create(
            minimumAmount = MINIMUM,
            itemTotal = itemTotal,
            amountBelowMinimum = MINIMUM - itemTotal,
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = cartItems.toList(),
                itemPrices = itemPrices,
                minimumAmount = MINIMUM,
                currency = USD,
                preorderConsolidation = preorderConsolidation,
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
        itemPrices[token()] = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(subtotal, USD),
            discountedTotalItemPrice = moneyOf(subtotal, USD),
        )
        return this
    }

    private fun CartItem.token(): Token<CART_ITEM> = token!!.toToken()

    private object MergeEveryPreorderIntoInStock : PreorderShipmentConsolidation {
        override fun mergesIntoInStock(preorderShipDate: LocalDate?): Boolean = true

        override fun <T> clusterByShipDate(shipments: List<T>, shipDateOf: (T) -> LocalDate?): List<List<T>> {
            return shipments.map { listOf(it) }
        }
    }
}
