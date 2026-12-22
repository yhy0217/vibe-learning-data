package com.faire.carts.nudges.purchasability

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val NOW_MILLIS = 1_760_000_000_000L
private const val ONE_HOUR_MILLIS = 3_600_000L
private const val MILLIS_PER_DAY = 86_400_000L
private const val PENALTY_CENTS_PER_DAY = 20_00L

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FeaturedCartPickResolverTest {
    private val brandTokenA = Token.generate<BRAND>()
    private val brandTokenB = Token.generate<BRAND>()
    private val brandTokenC = Token.generate<BRAND>()
    private val brandTokenD = Token.generate<BRAND>()

    @Test
    fun `bigger checkout-ready cart wins despite an older restock`() {
        val biggerButOlder = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(20))
        val smallerButFresher = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(2))
        val biggerBrandCart = brandCart(brandTokenA, biggerButOlder)

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                biggerBrandCart,
                brandCart(brandTokenB, smallerButFresher),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -600_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -150_00L),
            ),
        )!!

        with(pick) {
            assertThat(candidate).isEqualTo(biggerButOlder)
            assertThat(brandCart).isEqualTo(biggerBrandCart.brandCart)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `fresher checkout-ready cart wins when the margin is smaller`() {
        val biggerButOlder = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(20))
        val smallerButFresher = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(2))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, biggerButOlder),
                brandCart(brandTokenB, smallerButFresher),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -300_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -150_00L),
            ),
        )!!

        with(pick) {
            assertThat(candidate).isEqualTo(smallerButFresher)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `with no checkout-ready cart the lowest score wins`() {
        val belowMinimum = candidate(brandTokenC, restockedAtMillis = daysBeforeNow(5))
        val newestOfUnavailable = candidate(brandTokenD, restockedAtMillis = daysBeforeNow(10))
        val olderOfUnavailable = candidate(brandTokenD, restockedAtMillis = daysBeforeNow(10) - ONE_HOUR_MILLIS)

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenC, belowMinimum),
                brandCart(brandTokenD, olderOfUnavailable, newestOfUnavailable, hasUnavailableItem = true),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenC to stats(brandTokenC, amountBelowMinimumCents = 40_00L),
                brandTokenD to stats(brandTokenD, amountBelowMinimumCents = -80_00L),
            ),
        )!!

        with(pick) {
            assertThat(candidate).isEqualTo(newestOfUnavailable)
            assertThat(checkoutReady).isFalse()
        }
    }

    @Test
    fun `checkout-ready cart beats a larger cart that is not ready`() {
        val ready = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))
        val largerButUnavailable = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(1))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenB, largerButUnavailable, hasUnavailableItem = true),
                brandCart(brandTokenA, ready),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -20_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -900_00L),
            ),
        )!!

        with(pick) {
            assertThat(candidate).isEqualTo(ready)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `checkout-ready cart beats a fresher cart that is below its minimum`() {
        val readyButOlder = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(30))
        val belowMinimumButFresher = candidate(brandTokenB, restockedAtMillis = NOW_MILLIS)

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenB, belowMinimumButFresher),
                brandCart(brandTokenA, readyButOlder),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -20_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = 5_00L),
            ),
        )!!

        with(pick) {
            assertThat(candidate).isEqualTo(readyButOlder)
            assertThat(checkoutReady).isTrue()
        }
    }

    @Test
    fun `restock age counts from the newest candidate of the brand cart`() {
        val olderInA = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(25))
        val newestInA = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))
        val onlyInB = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(10))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, olderInA, newestInA),
                brandCart(brandTokenB, onlyInB),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -10_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -50_00L),
            ),
        )!!

        assertThat(pick.candidate).isEqualTo(newestInA)
    }

    @Test
    fun `equal scores go to the latest restock, then the lowest cart item token`() {
        val sortedTokens = List(2) { Token.generate<CART_ITEM>() }.sortedBy { it.id }
        val lowerToken = sortedTokens.first()
        val higherToken = sortedTokens.last()
        val olderRestockLowerToken = candidate(
            brandTokenA,
            restockedAtMillis = daysBeforeNow(3),
            cartItemToken = lowerToken,
        )
        val latestRestockHigherToken = candidate(
            brandTokenB,
            restockedAtMillis = daysBeforeNow(1),
            cartItemToken = higherToken,
        )
        val sameRestockHigherToken = candidate(
            brandTokenC,
            restockedAtMillis = daysBeforeNow(1),
            cartItemToken = higherToken,
        )
        val sameRestockLowerToken = candidate(
            brandTokenD,
            restockedAtMillis = daysBeforeNow(1),
            cartItemToken = lowerToken,
        )

        val byRestock = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, olderRestockLowerToken),
                brandCart(brandTokenB, latestRestockHigherToken),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -140_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -100_00L),
            ),
        )!!
        val byToken = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenC, sameRestockHigherToken),
                brandCart(brandTokenD, sameRestockLowerToken),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenC to stats(brandTokenC, amountBelowMinimumCents = -100_00L),
                brandTokenD to stats(brandTokenD, amountBelowMinimumCents = -100_00L),
            ),
        )!!

        assertThat(byRestock.candidate).isEqualTo(latestRestockHigherToken)
        assertThat(byToken.candidate).isEqualTo(sameRestockLowerToken)
    }

    @Test
    fun `zero penalty picks the checkout-ready cart furthest above its minimum, then the latest restock`() {
        val notReady = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))
        val readyTiedButOlder = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(25))
        val readyButSmaller = candidate(brandTokenC, restockedAtMillis = daysBeforeNow(2))
        val readyTiedAndNewer = candidate(brandTokenD, restockedAtMillis = daysBeforeNow(20))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, notReady, hasUnavailableItem = true),
                brandCart(brandTokenB, readyTiedButOlder),
                brandCart(brandTokenC, readyButSmaller),
                brandCart(brandTokenD, readyTiedAndNewer),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -900_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -30_00L),
                brandTokenC to stats(brandTokenC, amountBelowMinimumCents = -15_00L),
                brandTokenD to stats(brandTokenD, amountBelowMinimumCents = -30_00L),
            ),
            restockAgePenaltyCentsPerDay = 0L,
        )!!

        assertThat(pick.candidate).isEqualTo(readyTiedAndNewer)
    }

    @Test
    fun `zero penalty picks the smallest shortfall when every brand cart is below its minimum`() {
        val largeShortfall = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(2))
        val smallShortfallOldestRestock = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(3))
        val mediumShortfallLatestRestock = candidate(brandTokenC, restockedAtMillis = daysBeforeNow(1))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, largeShortfall),
                brandCart(brandTokenB, smallShortfallOldestRestock),
                brandCart(brandTokenC, mediumShortfallLatestRestock),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 90_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = 5_00L),
                brandTokenC to stats(brandTokenC, amountBelowMinimumCents = 40_00L),
            ),
            restockAgePenaltyCentsPerDay = 0L,
        )!!

        assertThat(pick.candidate).isEqualTo(smallShortfallOldestRestock)
    }

    @Test
    fun `restock later than now counts as age zero`() {
        val restockedAfterNow = candidate(brandTokenA, restockedAtMillis = NOW_MILLIS + 5 * MILLIS_PER_DAY)
        val restockedAtNow = candidate(brandTokenB, restockedAtMillis = NOW_MILLIS)

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, restockedAfterNow),
                brandCart(brandTokenB, restockedAtNow),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -10_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = -30_00L),
            ),
        )!!

        assertThat(pick.candidate).isEqualTo(restockedAtNow)
    }

    @Test
    fun `zero minimum counts the whole brand cart total as above the minimum`() {
        val zeroMinimum = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(3))
        val metMinimum = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(1))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, zeroMinimum),
                brandCart(brandTokenB, metMinimum),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(
                    brandToken = brandTokenA,
                    amountBelowMinimumCents = -30_00L,
                    minimumCents = 0L,
                    itemTotalCents = 30_00L,
                ),
                brandTokenB to stats(
                    brandToken = brandTokenB,
                    amountBelowMinimumCents = -20_00L,
                    minimumCents = 50_00L,
                    itemTotalCents = 70_00L,
                ),
            ),
            restockAgePenaltyCentsPerDay = 0L,
        )!!

        assertThat(pick.candidate).isEqualTo(zeroMinimum)
    }

    @Test
    fun `single candidate is featured`() {
        val only = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))

        val pick = pickFeaturedCart(
            brandCarts = listOf(brandCart(brandTokenA, only)),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 25_00L)),
        )!!

        assertThat(pick.candidate).isEqualTo(only)
    }

    @Test
    fun `single brand cart features its latest restock`() {
        val older = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(3))
        val latest = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))

        val pick = pickFeaturedCart(
            brandCarts = listOf(brandCart(brandTokenA, older, latest)),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 25_00L)),
        )!!

        assertThat(pick.candidate).isEqualTo(latest)
    }

    @Test
    fun `same second restocks within a brand cart feature the lower cart item token`() {
        val sortedTokens = List(2) { Token.generate<CART_ITEM>() }.sortedBy { it.id }
        val lowerTokenCandidate = candidate(
            brandTokenA,
            restockedAtMillis = daysBeforeNow(1),
            cartItemToken = sortedTokens.first(),
        )
        val higherTokenCandidate = candidate(
            brandTokenA,
            restockedAtMillis = daysBeforeNow(1),
            cartItemToken = sortedTokens.last(),
        )

        val pick = pickFeaturedCart(
            brandCarts = listOf(brandCart(brandTokenA, higherTokenCandidate, lowerTokenCandidate)),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 0L)),
        )!!

        assertThat(pick.candidate).isEqualTo(lowerTokenCandidate)
    }

    @Test
    fun `brand without stats is never picked`() {
        val withoutStats = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))
        val withStats = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(3))

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, withoutStats),
                brandCart(brandTokenB, withStats),
            ),
            brandStatsByBrandToken = mapOf(brandTokenB to stats(brandTokenB, amountBelowMinimumCents = 25_00L)),
        )!!
        val noStats = pickFeaturedCart(
            brandCarts = listOf(brandCart(brandTokenA, withoutStats)),
            brandStatsByBrandToken = mapOf(),
        )

        assertThat(pick.candidate).isEqualTo(withStats)
        assertThat(noStats).isNull()
    }

    @Test
    fun `brand cart with an unset amount below its minimum is never picked`() {
        val withoutAmount = candidate(brandTokenA, restockedAtMillis = daysBeforeNow(1))
        val farBelowMinimum = candidate(brandTokenB, restockedAtMillis = daysBeforeNow(3))
        val statsWithoutAmount = BrandStatsWithItemBreakdown(
            brandStats = BrandStatsFixture.create(
                brandToken = brandTokenA,
                amountBelowMinimum = FaireMoney(amountCents = null, currency = "USD"),
            ),
            itemsToTotal = mapOf(),
        )

        val pick = pickFeaturedCart(
            brandCarts = listOf(
                brandCart(brandTokenA, withoutAmount),
                brandCart(brandTokenB, farBelowMinimum),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to statsWithoutAmount,
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = 90_00L),
            ),
        )!!
        val alone = pickFeaturedCart(
            brandCarts = listOf(brandCart(brandTokenA, withoutAmount)),
            brandStatsByBrandToken = mapOf(brandTokenA to statsWithoutAmount),
        )

        assertThat(pick.candidate).isEqualTo(farBelowMinimum)
        assertThat(alone).isNull()
    }

    @Test
    fun `brand cart exactly at its minimum is checkout-ready`() {
        val atMinimum = brandCart(brandTokenA, candidate(brandTokenA, restockedAtMillis = NOW_MILLIS))

        val pick = pickFeaturedCart(
            brandCarts = listOf(atMinimum),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 0L)),
        )!!

        assertThat(pick.checkoutReady).isTrue()
    }

    @Test
    fun `brand cart one cent below its minimum is not checkout-ready`() {
        val belowMinimum = brandCart(brandTokenA, candidate(brandTokenA, restockedAtMillis = NOW_MILLIS))

        val pick = pickFeaturedCart(
            brandCarts = listOf(belowMinimum),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = 1L)),
        )!!

        assertThat(pick.checkoutReady).isFalse()
    }

    @Test
    fun `brand cart above its minimum with an unavailable item is not checkout-ready`() {
        val withUnavailableItem = brandCart(
            brandTokenA,
            candidate(brandTokenA, restockedAtMillis = NOW_MILLIS),
            hasUnavailableItem = true,
        )

        val pick = pickFeaturedCart(
            brandCarts = listOf(withUnavailableItem),
            brandStatsByBrandToken = mapOf(brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -50_00L)),
        )!!

        assertThat(pick.checkoutReady).isFalse()
    }

    @Test
    fun `counts the checkout-ready brand carts`() {
        val checkoutReadyCount = FeaturedCartPickResolver.countCheckoutReady(
            brandCarts = listOf(
                brandCart(brandTokenA, candidate(brandTokenA, restockedAtMillis = NOW_MILLIS)),
                brandCart(brandTokenB, candidate(brandTokenB, restockedAtMillis = NOW_MILLIS)),
                brandCart(brandTokenC, candidate(brandTokenC, restockedAtMillis = NOW_MILLIS), hasUnavailableItem = true),
            ),
            brandStatsByBrandToken = mapOf(
                brandTokenA to stats(brandTokenA, amountBelowMinimumCents = -10_00L),
                brandTokenB to stats(brandTokenB, amountBelowMinimumCents = 0L),
                brandTokenC to stats(brandTokenC, amountBelowMinimumCents = -50_00L),
            ),
        )

        assertThat(checkoutReadyCount).isEqualTo(2)
    }

    private fun pickFeaturedCart(
        brandCarts: List<BackInStockBrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
        restockAgePenaltyCentsPerDay: Long = PENALTY_CENTS_PER_DAY,
    ): FeaturedCartPick? {
        return FeaturedCartPickResolver.pick(
            brandCarts = brandCarts,
            brandStatsByBrandToken = brandStatsByBrandToken,
            nowMillis = NOW_MILLIS,
            restockAgePenaltyCentsPerDay = restockAgePenaltyCentsPerDay,
        )
    }

    private fun daysBeforeNow(days: Long): Long = NOW_MILLIS - days * MILLIS_PER_DAY

    private fun candidate(
        brandToken: Token<BRAND>,
        restockedAtMillis: Long,
        cartItemToken: Token<CART_ITEM> = Token.generate(),
    ): BackInStockCandidate = BackInStockCandidate(
        cartItemToken = cartItemToken,
        productOptionToken = Token.generate(),
        brandToken = brandToken,
        quantity = 1L,
        addedToCartAtMillis = restockedAtMillis - ONE_HOUR_MILLIS,
        restockedAtMillis = restockedAtMillis,
    )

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

    private fun stats(
        brandToken: Token<BRAND>,
        amountBelowMinimumCents: Long,
        minimumCents: Long = 100_00L,
        itemTotalCents: Long = minimumCents - amountBelowMinimumCents,
    ): BrandStatsWithItemBreakdown = BrandStatsWithItemBreakdown(
        brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            minimumAmount = moneyOf(minimumCents, "USD"),
            itemTotal = moneyOf(itemTotalCents, "USD"),
            amountBelowMinimum = moneyOf(amountBelowMinimumCents, "USD"),
        ),
        itemsToTotal = mapOf(),
    )
}
