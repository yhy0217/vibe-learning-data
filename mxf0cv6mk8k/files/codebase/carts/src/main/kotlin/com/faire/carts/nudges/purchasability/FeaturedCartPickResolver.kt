package com.faire.carts.nudges.purchasability

import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * Decides which brand cart a back-in-stock alert features, and which of its items. A brand cart that reaches its
 * order minimum, with every item that is not saved for later available, can be checked out as it is, so the alert
 * favors those brand carts. Among them, or among all when none can be checked out, the lowest score wins: the amount
 * below the minimum plus a penalty for each day since the brand cart's newest candidate restocked, so that a recent
 * restock can beat a brand cart that is further above its minimum.
 *
 * A brand with separate order minimums checks out each shipment on its own, so when a brand cart is split into two or
 * more shipments, both the minimum test and the score read the shipment holding the featured candidate, the one the
 * alert describes, instead of the whole brand cart. The unavailable-item test still covers the whole brand cart, so an
 * unavailable item in any of its shipments keeps it from being checkout-ready.
 */
internal object FeaturedCartPickResolver {
    /**
     * Newest restock first. Restock times are stored to the second, so ties are common, and the lowest cart item
     * token breaks them to keep the pick the same from one request to the next.
     */
    val restockOrder: Comparator<BackInStockCandidate> = compareByDescending<BackInStockCandidate> {
        it.restockedAtMillis
    }.thenBy { it.cartItemToken.id }

    /**
     * Picks the brand cart to feature and returns it with its first candidate in [restockOrder]. When any brand cart
     * is checkout-ready only those compete, otherwise all do. The lowest score wins: the amount below the minimum, read
     * from [FeaturedCartPick.shipment] when it is set and from the brand cart's stats otherwise, unclamped so that a
     * brand cart further above its minimum scores lower, plus [restockAgePenaltyCentsPerDay] for each day, fractions
     * included, from the returned candidate's restock to [nowMillis]; a restock later than [nowMillis] counts as no
     * days. The penalty must be in the minor units of the stats' currency, and the score is scaled by the milliseconds
     * in a day so that it compares exactly in integers. Equal scores go to the brand cart whose returned candidate
     * comes first in [restockOrder]. Brand carts without stats, or with stats that leave the brand cart's amount below
     * the minimum unset, are skipped, and the result is null when none is left.
     */
    fun pick(
        brandCarts: List<BackInStockBrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
        nowMillis: Long,
        restockAgePenaltyCentsPerDay: Long,
    ): FeaturedCartPick? {
        val picks = possiblePicks(brandCarts, brandStatsByBrandToken)
        val competingPicks = picks.filter { it.checkoutReady }.ifEmpty { picks }

        return competingPicks.minWithOrNull(featuredCartOrder(nowMillis, restockAgePenaltyCentsPerDay))
    }

    /**
     * Counts the brand carts that [pick] would treat as checkout-ready, by the same rule and skipping the same brand
     * carts, so that what is reported about a pick matches how it was made.
     */
    fun countCheckoutReady(
        brandCarts: List<BackInStockBrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
    ): Int = possiblePicks(brandCarts, brandStatsByBrandToken).count { it.checkoutReady }

    private fun possiblePicks(
        brandCarts: List<BackInStockBrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
    ): List<FeaturedCartPick> {
        return brandCarts.mapNotNull { brandCart ->
            val brandStats = brandStatsByBrandToken[brandCart.brandToken] ?: return@mapNotNull null
            if (brandStats.brandStats.amountBelowMinimum.amountCents == null) return@mapNotNull null

            brandCart.candidates
                .minWithOrNull(restockOrder)
                ?.let { candidate ->
                    val shipment = brandStats.brandStats.shipmentHolding(candidate.cartItemToken)
                    FeaturedCartPick(
                        candidate = candidate,
                        brandCart = brandCart.brandCart,
                        brandStats = brandStats,
                        checkoutReady = isCheckoutReady(brandCart, amountBelowMinimumCents(shipment, brandStats)),
                        shipment = shipment,
                    )
                }
        }
    }

    /**
     * The one amount both the checkout-ready test and the score read, so the two always judge the same shipment.
     * The brand cart's amount is never null for the brand carts [possiblePicks] keeps.
     */
    private fun amountBelowMinimumCents(
        shipment: BackInStockShipment?,
        brandStats: BrandStatsWithItemBreakdown,
    ): Long {
        val shipmentAmountCents = shipment?.shipment?.amountBelowMinimum?.amountCents
        return shipmentAmountCents ?: brandStats.brandStats.amountBelowMinimum.amountCents!!
    }

    private fun isCheckoutReady(brandCart: BackInStockBrandCart, amountBelowMinimumCents: Long): Boolean {
        return amountBelowMinimumCents <= 0L && !brandCart.hasUnavailableItem
    }

    private fun featuredCartOrder(nowMillis: Long, restockAgePenaltyCentsPerDay: Long): Comparator<FeaturedCartPick> {
        return compareBy<FeaturedCartPick> { score(it, nowMillis, restockAgePenaltyCentsPerDay) }
            .thenBy(restockOrder) { it.candidate }
    }

    private fun score(pick: FeaturedCartPick, nowMillis: Long, restockAgePenaltyCentsPerDay: Long): Long {
        val amountBelowMinimumCents = amountBelowMinimumCents(pick.shipment, pick.brandStats)
        val restockAgeMillis = (nowMillis - pick.candidate.restockedAtMillis).coerceAtLeast(0L)
        return amountBelowMinimumCents * MILLIS_PER_DAY + restockAgePenaltyCentsPerDay * restockAgeMillis
    }
}
