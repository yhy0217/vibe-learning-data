package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.BrandStatsWithShipmentsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val ONE_HOUR_MILLIS = 3_600_000L
private const val MILLIS_PER_DAY = 86_400_000L
private const val PENALTY_CENTS_PER_DAY = 20_00L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FeaturedCartPickResolverShipmentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandStatsWithShipmentsFixture: BrandStatsWithShipmentsFixture

    private val brandTokenA = Token.generate<BRAND>()
    private val brandTokenB = Token.generate<BRAND>()
    private val brandTokenC = Token.generate<BRAND>()

    @Test
    fun `should not count a brand cart at its minimum as checkout-ready when the item's shipment is below it`() {
        val restockedItem = CartItemFixture.create()
        val splitBrandCart = brandCart(brandTokenA, candidate(restockedItem, brandTokenA, daysAgo = 1))
        val readyBrandCart = brandCart(brandTokenB, candidate(CartItemFixture.create(), brandTokenB, daysAgo = 5))
        val splitStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(restockedItem to 100_00L, preorderItem(daysAhead = 30) to 300_00L),
            amountBelowMinimumCents = -200_00L,
            brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
        )
        val statsByBrandToken = mapOf(
            brandTokenA to withBreakdown(splitStats),
            brandTokenB to withBreakdown(BrandStatsFixture.create(amountBelowMinimum = moneyOf(-50_00L, USD))),
        )

        val alone = pick(listOf(splitBrandCart), statsByBrandToken)!!
        val picked = pick(listOf(splitBrandCart, readyBrandCart), statsByBrandToken)!!

        with(alone) {
            assertThat(checkoutReady).isFalse()
            assertThat(shipment!!.shipment.amountBelowMinimum.amountCents).isEqualTo(100_00L)
        }
        with(picked) {
            assertThat(brandCart).isEqualTo(readyBrandCart.brandCart)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `should count a brand cart as checkout-ready when the item's shipment reaches its minimum and another shipment doesn't`() {
        val restockedItem = CartItemFixture.create()
        val splitBrandCart = brandCart(brandTokenA, candidate(restockedItem, brandTokenA, daysAgo = 5))
        val belowMinimumBrandCart = brandCart(
            brandTokenB,
            candidate(CartItemFixture.create(), brandTokenB, daysAgo = 1),
        )
        val splitStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(restockedItem to 200_00L, preorderItem(daysAhead = 30) to 10_00L),
            amountBelowMinimumCents = -10_00L,
            brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
        )

        val picked = pick(
            brandCarts = listOf(belowMinimumBrandCart, splitBrandCart),
            statsByBrandToken = mapOf(
                brandTokenA to withBreakdown(splitStats),
                brandTokenB to withBreakdown(BrandStatsFixture.create(amountBelowMinimum = moneyOf(5_00L, USD))),
            ),
        )!!

        with(picked) {
            assertThat(brandCart).isEqualTo(splitBrandCart.brandCart)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `should pick the brand cart whose item's shipment is furthest above its minimum, not the whole brand cart`() {
        val itemA = CartItemFixture.create()
        val itemB = CartItemFixture.create()
        val brandCartA = brandCart(brandTokenA, candidate(itemA, brandTokenA, daysAgo = 1))
        val brandCartB = brandCart(brandTokenB, candidate(itemB, brandTokenB, daysAgo = 1))
        val statsA = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(itemA to 300_00L, preorderItem(daysAhead = 30) to 250_00L),
            amountBelowMinimumCents = -350_00L,
        )
        val statsB = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(itemB to 220_00L, preorderItem(daysAhead = 30) to 600_00L),
            amountBelowMinimumCents = -620_00L,
        )

        val picked = pick(
            brandCarts = listOf(brandCartB, brandCartA),
            statsByBrandToken = mapOf(brandTokenA to withBreakdown(statsA), brandTokenB to withBreakdown(statsB)),
        )!!

        with(picked) {
            assertThat(brandCart).isEqualTo(brandCartA.brandCart)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `should rank a split brand cart whose item's shipment is above its minimum over one exactly at it`() {
        val aboveItem = CartItemFixture.create()
        val atItem = CartItemFixture.create()
        val aboveBrandCart = brandCart(brandTokenA, candidate(aboveItem, brandTokenA, daysAgo = 2))
        val atBrandCart = brandCart(brandTokenB, candidate(atItem, brandTokenB, daysAgo = 1))
        val aboveStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(aboveItem to 250_00L, preorderItem(daysAhead = 30) to 10_00L),
            amountBelowMinimumCents = -60_00L,
        )
        val atStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(atItem to 200_00L, preorderItem(daysAhead = 30) to 100_00L),
            amountBelowMinimumCents = -100_00L,
        )

        val picked = pick(
            brandCarts = listOf(atBrandCart, aboveBrandCart),
            statsByBrandToken = mapOf(
                brandTokenA to withBreakdown(aboveStats),
                brandTokenB to withBreakdown(atStats),
            ),
        )!!

        with(picked) {
            assertThat(brandCart).isEqualTo(aboveBrandCart.brandCart)
            assertThat(shipment!!.shipment.amountBelowMinimum.amountCents).isEqualTo(-50_00L)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `should score split brand carts below their minimums by their items' shipments`() {
        val olderItem = CartItemFixture.create()
        val fresherItem = CartItemFixture.create()
        val olderBrandCart = brandCart(brandTokenA, candidate(olderItem, brandTokenA, daysAgo = 2))
        val fresherBrandCart = brandCart(brandTokenB, candidate(fresherItem, brandTokenB, daysAgo = 1))
        val olderStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(olderItem to 150_00L, preorderItem(daysAhead = 30) to 50_00L),
            amountBelowMinimumCents = 50_00L,
            brandState = BrandCartV2.State.BELOW_MINIMUM,
        )
        val fresherStats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(fresherItem to 50_00L, preorderItem(daysAhead = 30) to 150_00L),
            amountBelowMinimumCents = 50_00L,
            brandState = BrandCartV2.State.BELOW_MINIMUM,
        )

        val picked = pick(
            brandCarts = listOf(fresherBrandCart, olderBrandCart),
            statsByBrandToken = mapOf(
                brandTokenA to withBreakdown(olderStats),
                brandTokenB to withBreakdown(fresherStats),
            ),
        )!!

        with(picked) {
            assertThat(brandCart).isEqualTo(olderBrandCart.brandCart)
            assertThat(checkoutReady).isFalse()
        }
    }

    @Test
    fun `should keep the newest restock as the candidate when an older one sits in a ready shipment`() {
        val newestItem = CartItemFixture.create()
        val olderPreorderItem = preorderItem(daysAhead = 30)
        val newest = candidate(newestItem, brandTokenA, daysAgo = 1)
        val stats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(newestItem to 100_00L, olderPreorderItem to 300_00L),
        )

        val picked = pick(
            brandCarts = listOf(brandCart(brandTokenA, candidate(olderPreorderItem, brandTokenA, daysAgo = 3), newest)),
            statsByBrandToken = mapOf(brandTokenA to withBreakdown(stats)),
        )!!

        with(picked) {
            assertThat(candidate).isEqualTo(newest)
            assertThat(shipment!!.position).isEqualTo(1)
            assertThat(checkoutReady).isFalse()
        }
    }

    @Test
    fun `should keep a brand cart off the ready list when another shipment holds an unavailable item`() {
        val restockedItem = CartItemFixture.create()
        val stats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(restockedItem to 250_00L, preorderItem(daysAhead = 30) to 250_00L),
        )

        val picked = pick(
            brandCarts = listOf(
                brandCart(brandTokenA, candidate(restockedItem, brandTokenA, daysAgo = 1), hasUnavailableItem = true),
            ),
            statsByBrandToken = mapOf(brandTokenA to withBreakdown(stats)),
        )!!

        with(picked) {
            assertThat(shipment!!.shipment.isAboveMinimum).isTrue()
            assertThat(checkoutReady).isFalse()
        }
    }

    @Test
    fun `should count the checkout-ready brand carts by the same shipment the pick reads`() {
        val shipmentBelowItem = CartItemFixture.create()
        val shipmentAtItem = CartItemFixture.create()
        val brandCarts = listOf(
            brandCart(brandTokenA, candidate(shipmentBelowItem, brandTokenA, daysAgo = 1)),
            brandCart(brandTokenB, candidate(shipmentAtItem, brandTokenB, daysAgo = 2)),
            brandCart(brandTokenC, candidate(CartItemFixture.create(), brandTokenC, daysAgo = 3)),
        )
        val statsByBrandToken = mapOf(
            brandTokenA to withBreakdown(
                brandStatsWithShipmentsFixture.create(
                    subtotalCentsByCartItem = mapOf(
                        shipmentBelowItem to 100_00L,
                        preorderItem(daysAhead = 30) to 300_00L,
                    ),
                    amountBelowMinimumCents = -900_00L,
                    brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
                ),
            ),
            brandTokenB to withBreakdown(
                brandStatsWithShipmentsFixture.create(
                    subtotalCentsByCartItem = mapOf(
                        shipmentAtItem to 200_00L,
                        preorderItem(daysAhead = 30) to 10_00L,
                    ),
                    amountBelowMinimumCents = -10_00L,
                    brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
                ),
            ),
            brandTokenC to withBreakdown(BrandStatsFixture.create(amountBelowMinimum = moneyOf(-10_00L, USD))),
        )

        val checkoutReadyCount = FeaturedCartPickResolver.countCheckoutReady(brandCarts, statsByBrandToken)
        val picked = pick(brandCarts, statsByBrandToken)!!

        assertThat(checkoutReadyCount).isEqualTo(2)
        with(picked) {
            assertThat(checkoutReady).isTrue()
            assertThat(brandCart).isEqualTo(brandCarts[1].brandCart)
        }
    }

    @Test
    fun `should pick between brand carts with fewer than two shipments by their brand-level amounts`() {
        val singleShipmentItem = CartItemFixture.create()
        val singleShipmentBrandCart = brandCart(brandTokenA, candidate(singleShipmentItem, brandTokenA, daysAgo = 1))
        val noShipmentsBrandCart = brandCart(brandTokenB, candidate(CartItemFixture.create(), brandTokenB, daysAgo = 1))

        val picked = pick(
            brandCarts = listOf(noShipmentsBrandCart, singleShipmentBrandCart),
            statsByBrandToken = mapOf(
                brandTokenA to withBreakdown(
                    brandStatsWithShipmentsFixture.create(
                        subtotalCentsByCartItem = mapOf(singleShipmentItem to 300_00L),
                        amountBelowMinimumCents = -100_00L,
                    ),
                ),
                brandTokenB to withBreakdown(BrandStatsFixture.create(amountBelowMinimum = moneyOf(-50_00L, USD))),
            ),
        )!!

        with(picked) {
            assertThat(brandCart).isEqualTo(singleShipmentBrandCart.brandCart)
            assertThat(shipment).isNull()
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `should read the brand-level amount when the brand cart has a single shipment`() {
        val item = CartItemFixture.create()
        val stats = brandStatsWithShipmentsFixture.create(
            subtotalCentsByCartItem = mapOf(item to 300_00L),
            amountBelowMinimumCents = 20_00L,
            brandState = BrandCartV2.State.BELOW_MINIMUM,
        )

        val picked = pick(
            brandCarts = listOf(brandCart(brandTokenA, candidate(item, brandTokenA, daysAgo = 1))),
            statsByBrandToken = mapOf(brandTokenA to withBreakdown(stats)),
        )!!

        assertThat(stats.shipments!!.shipments.single().isAboveMinimum).isTrue()
        with(picked) {
            assertThat(shipment).isNull()
            assertThat(checkoutReady).isFalse()
        }
    }

    private fun pick(
        brandCarts: List<BackInStockBrandCart>,
        statsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
    ): FeaturedCartPick? {
        return FeaturedCartPickResolver.pick(
            brandCarts = brandCarts,
            brandStatsByBrandToken = statsByBrandToken,
            nowMillis = clock.currentTimeMillis(),
            restockAgePenaltyCentsPerDay = PENALTY_CENTS_PER_DAY,
        )
    }

    private fun candidate(item: CartItem, brandToken: Token<BRAND>, daysAgo: Long): BackInStockCandidate {
        val restockedAtMillis = clock.currentTimeMillis() - daysAgo * MILLIS_PER_DAY
        return BackInStockCandidate(
            cartItemToken = item.token!!.toToken(),
            productOptionToken = Token.generate(),
            brandToken = brandToken,
            quantity = 1L,
            addedToCartAtMillis = restockedAtMillis - ONE_HOUR_MILLIS,
            restockedAtMillis = restockedAtMillis,
        )
    }

    private fun brandCart(
        brandToken: Token<BRAND>,
        vararg candidates: BackInStockCandidate,
        hasUnavailableItem: Boolean = false,
    ): BackInStockBrandCart {
        return BackInStockBrandCart(
            brandToken = brandToken,
            brandCart = BrandCartFixture.create(brandToken = brandToken),
            candidates = candidates.toList(),
            buyableItems = listOf(),
            hasUnavailableItem = hasUnavailableItem,
        )
    }

    private fun withBreakdown(brandStats: BrandStats): BrandStatsWithItemBreakdown {
        return BrandStatsWithItemBreakdown(brandStats = brandStats, itemsToTotal = mapOf())
    }

    private fun preorderItem(daysAhead: Int): CartItem {
        return CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(daysAhead).millis,
            expectedShipWindowDays = 14,
        )
    }
}
