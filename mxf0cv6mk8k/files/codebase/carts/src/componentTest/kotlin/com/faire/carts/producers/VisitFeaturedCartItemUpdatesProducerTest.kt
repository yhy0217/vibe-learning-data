package com.faire.carts.producers

import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandCartsByBrandTokensParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemUpdatesProducerTest {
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
    private lateinit var visitFeaturedCartItemUpdatesProducer: VisitFeaturedCartItemUpdatesProducer

    private val brandToken = Token.generate<BRAND>()
    private val brandCart = BrandCart(token = Token.generate<BRAND_CART>().id, brandToken = brandToken.id)
    private val itemPrices = mutableMapOf<Token<CART_ITEM>, CartItemPriceInfo>()

    @Test
    fun `an update stores the edited item of the featured shipment`() {
        val editedItem = inStockItem()
        val brandStats = brandStats(inStockItem(), editedItem, preorderItem())

        val updates = produce(brandStats, brandStats.shipment(editedItem), editedCartItemTokens = setOf(editedItem.token()))

        assertThat(updates.cartItemTokenByBrandCart).containsExactlyEntriesOf(mapOf(brandCart.token() to editedItem.token()))
    }

    @Test
    fun `an update whose edited item left the featured shipment stores that shipment's first item`() {
        val inStockItem = inStockItem()
        val brandStats = brandStats(inStockItem, preorderItem())

        val updates = produce(brandStats, brandStats.shipment(inStockItem), editedCartItemTokens = setOf(Token.generate()))

        assertThat(updates.cartItemTokenByBrandCart).containsExactlyEntriesOf(mapOf(brandCart.token() to inStockItem.token()))
    }

    @Test
    fun `an update featuring no shipment clears the stored item`() {
        val updates = produce(brandStats(), featuredShipment = null, editedCartItemTokens = setOf(Token.generate()))

        assertThat(updates.cartItemTokenByBrandCart).containsExactlyEntriesOf(mapOf(brandCart.token() to null))
    }

    @Test
    fun `an update for an opted-out brand leaves the stored item alone`() {
        val editedItem = inStockItem()

        val updates = produce(
            BrandStatsFixture.create(brandToken = brandToken, shipments = null),
            featuredShipment = null,
            editedCartItemTokens = setOf(editedItem.token()),
        )

        assertThat(updates.cartItemTokenByBrandCart).isEmpty()
    }

    @Test
    fun `a fresh load stores nothing`() {
        val editedItem = inStockItem()
        val brandStats = brandStats(editedItem, preorderItem())

        val updates = produce(
            brandStats,
            brandStats.shipment(editedItem),
            editedCartItemTokens = setOf(editedItem.token()),
            retrievalParams = BrandCartsByBrandTokensParams(setOf()),
        )

        assertThat(updates.cartItemTokenByBrandCart).isEmpty()
    }

    private fun produce(
        brandStats: BrandStats,
        featuredShipment: BrandCartShipment?,
        editedCartItemTokens: Set<Token<CART_ITEM>>,
        retrievalParams: BrandCartRetrievalParams = FetchAfterCartUpdateParams(setOf(), mapOf(), mapOf()),
    ): VisitFeaturedCartItemUpdates {
        return visitFeaturedCartItemUpdatesProducer.produces(
            brandCarts = listOf(brandCart),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = mapOf(
                brandToken to BrandCartMinimumFields(
                    total = moneyOf(0L, USD),
                    amountBelowMinimum = moneyOf(0L, USD),
                    featuredSubtotal = moneyOf(0L, USD),
                    featuredShipmentGroupIdentifier = null,
                    featuredShipment = featuredShipment,
                ),
            ),
            editedCartItemTokens = editedCartItemTokens,
            validatedGetCartRequest = mockk<ValidatedGetCartRequest> { every { this@mockk.retrievalParams } returns retrievalParams },
        )
    }

    private fun brandStats(vararg cartItems: CartItem): BrandStats {
        return BrandStatsFixture.create(
            brandToken = brandToken,
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = cartItems.toList(),
                itemPrices = itemPrices,
                minimumAmount = moneyOf(100_00L, USD),
                currency = USD,
            ),
        )
    }

    private fun BrandStats.shipment(cartItem: CartItem): BrandCartShipment {
        return shipments!!.shipments.single { cartItem.token() in it.cartItemTokens }
    }

    private fun inStockItem(): CartItem = CartItemFixture.create().withPrice()

    private fun preorderItem(): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        ).withPrice()
    }

    private fun CartItem.withPrice(): CartItem {
        itemPrices[token()] = CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(50_00L, USD),
            discountedTotalItemPrice = moneyOf(50_00L, USD),
        )
        return this
    }

    private fun CartItem.token(): Token<CART_ITEM> = token!!.toToken()

    private fun BrandCart.token(): Token<BRAND_CART> = token!!.toToken()
}
