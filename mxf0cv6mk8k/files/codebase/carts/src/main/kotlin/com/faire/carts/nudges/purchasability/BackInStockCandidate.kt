package com.faire.carts.nudges.purchasability

import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem

/**
 * A cart item that a back-in-stock alert can feature: it is in the retailer's cart and not saved for later, and
 * its product option became purchasable again after the item was added, following a stock-out of at least the
 * configured minimum. [addedToCartAtMillis] restarts when the retailer re-adds a removed item or moves it back
 * from saved for later, and [restockedAtMillis] is the option's latest restock, the only one recorded.
 */
internal data class BackInStockCandidate(
    val cartItemToken: Token<CART_ITEM>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val brandToken: Token<BRAND>,
    val quantity: Long,
    val addedToCartAtMillis: Long,
    val restockedAtMillis: Long,
)

/**
 * A loaded candidate brand cart, narrowed to what the retailer can buy now as [BackInStockBrandCartFilter] defines it.
 * [brandCart] is kept as the cart data loaded it, so that the response can read the brand cart the pick was made on
 * without looking it up again; it still holds every item, buyable or not. [candidates] are its candidates that are
 * still buyable items, newest restock first in [FeaturedCartPickResolver.restockOrder]; [FeaturedCartPickResolver.pick]
 * finds the newest itself, so it does not rely on this order. [buyableItems] are all of the brand cart's buyable items,
 * candidates or not, which its stats and size count. [hasUnavailableItem] says whether it also holds an item that is
 * not saved for later but cannot be bought, which keeps it from being checkout-ready.
 */
internal data class BackInStockBrandCart(
    val brandToken: Token<BRAND>,
    val brandCart: BrandCart,
    val candidates: List<BackInStockCandidate>,
    val buyableItems: List<CartItem>,
    val hasUnavailableItem: Boolean,
)

/**
 * The candidate brand carts a back-in-stock lookup still compares, in the order of the candidate brand carts, and
 * the reason each of the others was dropped. Each filtering step carries the earlier drops over, so the last
 * selection holds every drop of the request once.
 */
internal data class BackInStockBrandCartSelection(
    val kept: List<BackInStockBrandCart>,
    val droppedReasonByBrandToken: Map<Token<BRAND>, BackInStockDroppedBrandCartMetric.Reason>,
)

/**
 * The candidate a back-in-stock alert features, with its brand cart as loaded and the stats of that brand cart, kept
 * together so the response reports the stats the pick was made on and the Faire Source label of the brand cart that
 * was picked. [checkoutReady] says whether that brand cart could be checked out as it is: [shipment] reaches its
 * minimum when it is set, the whole brand cart otherwise, and no item of the brand cart is unavailable. For the pick
 * that [FeaturedCartPickResolver.pick] returns, it is false only when none of the brand carts compared could.
 * [shipment] is the shipment holding the candidate when the brand cart splits into two or more, found with the pick so
 * that the pick's minimum test and score and the response's description all read that shipment without looking it up
 * again; null when the brand cart is not split or no shipment holds the candidate.
 */
internal data class FeaturedCartPick(
    val candidate: BackInStockCandidate,
    val brandCart: BrandCart,
    val brandStats: BrandStatsWithItemBreakdown,
    val checkoutReady: Boolean,
    val shipment: BackInStockShipment?,
)
