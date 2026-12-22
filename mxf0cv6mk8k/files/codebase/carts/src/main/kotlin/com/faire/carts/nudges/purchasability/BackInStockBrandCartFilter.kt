package com.faire.carts.nudges.purchasability

import com.faire.carts.availability.CartItemAvailabilityChecker
import com.faire.carts.availability.toAvailabilityCheck
import com.faire.carts.metrics.BackInStockDroppedBrandCartMetric.Reason
import com.faire.carts.v2.BrandStatsWithItemBreakdown
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartDataWithCartProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.money.isPositiveAmount
import com.faire.proto.carts.BrandCart

/**
 * Decides which candidate brand carts can make a good back-in-stock alert once their cart data has loaded, and
 * narrows each kept brand cart to the items the retailer can buy now. An item is buyable when it is not saved for
 * later and [CartItemAvailabilityChecker] does not flag it, as on the cart page. The check gets no prepack data, so
 * it never flags a prepack: that data would take another query, and an unavailable prepack is normally set to
 * quantity 0 and so does not load. An item whose product or option is missing from the loaded data counts as
 * unavailable, prepacks included, so a partial load drops items instead of failing the request. The cart data load
 * leaves such items out of its brand carts and returns them in [CartDataWithCartProduct.itemsMissingProductData], so
 * they are put back into their loaded brand carts before the check.
 */
internal object BackInStockBrandCartFilter {
    /**
     * Keeps the candidate brand carts that can make an alert, in the order of [candidatesByBrandToken], each with
     * its brand cart as loaded, its buyable items, the candidates still among them and whether it holds an
     * unavailable item that is not saved for later. Any other candidate brand cart is dropped for the first reason
     * that applies, checked in this order:
     * [Reason.CART_DATA_MISSING], [Reason.SAVED_FOR_LATER], [Reason.ON_VACATION], [Reason.NO_AVAILABLE_CANDIDATE].
     * Reasons that hold for the whole brand cart come before the item check, so a drop carries the reason that would
     * stand whatever happens to its items.
     */
    fun filterLoaded(
        candidatesByBrandToken: Map<Token<BRAND>, List<BackInStockCandidate>>,
        cartData: CartDataWithCartProduct,
    ): BackInStockBrandCartSelection {
        val brandCarts = withItemsMissingProductData(cartData)
        val brandCartsByBrandToken = brandCarts.associateBy { it.brandToken?.toToken<BRAND>() }
        val unavailableCartItemTokens = findUnavailableCartItemTokens(cartData = cartData, brandCarts = brandCarts)

        val kept = mutableListOf<BackInStockBrandCart>()
        val droppedReasonByBrandToken = mutableMapOf<Token<BRAND>, Reason>()
        for ((brandToken, candidates) in candidatesByBrandToken) {
            val brand = cartData.brands[brandToken]
            val brandCart = brandCartsByBrandToken[brandToken]
            if (brand == null || brandCart == null) {
                droppedReasonByBrandToken[brandToken] = Reason.CART_DATA_MISSING
                continue
            }

            val (unavailableItems, buyableItems) = brandCart.items.asSequence()
                .filter { it.savedForLater != true }
                .partition { it.token!!.toToken<CART_ITEM>() in unavailableCartItemTokens }
            val buyableCartItemTokens = buyableItems.mapToSet { it.token!!.toToken<CART_ITEM>() }
            val availableCandidates = candidates
                .filter { it.cartItemToken in buyableCartItemTokens }
                .sortedWith(FeaturedCartPickResolver.restockOrder)

            val dropReason = findDropReason(
                brand = brand,
                brandCart = brandCart,
                availableCandidates = availableCandidates,
            )
            if (dropReason == null) {
                kept += BackInStockBrandCart(
                    brandToken = brandToken,
                    brandCart = brandCart,
                    candidates = availableCandidates,
                    buyableItems = buyableItems,
                    hasUnavailableItem = unavailableItems.isNotEmpty(),
                )
            } else {
                droppedReasonByBrandToken[brandToken] = dropReason
            }
        }

        return BackInStockBrandCartSelection(
            kept = kept,
            droppedReasonByBrandToken = droppedReasonByBrandToken,
        )
    }

    /**
     * Drops the kept brand carts whose buyable total is above the brand's order maximum, which blocks checkout on
     * the cart page. [brandStatsByBrandToken] must be computed over the cart data from [toBuyableCartData], so that
     * the maximum is judged on what the retailer can buy. The earlier drops are carried over, so the result holds
     * every drop of the request. A kept brand cart without stats stays kept, and the pick skips it.
     */
    fun filterAboveMaximum(
        selection: BackInStockBrandCartSelection,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStatsWithItemBreakdown>,
    ): BackInStockBrandCartSelection {
        val (aboveMaximum, kept) = selection.kept.partition {
            brandStatsByBrandToken[it.brandToken]?.brandStats?.amountOverMaximum?.isPositiveAmount() == true
        }

        return BackInStockBrandCartSelection(
            kept = kept,
            droppedReasonByBrandToken = selection.droppedReasonByBrandToken +
                aboveMaximum.associate { it.brandToken to Reason.ABOVE_MAXIMUM },
        )
    }

    /**
     * Returns [cartData] narrowed to [brandCarts] and their buyable items, in its cart items and in each brand cart's
     * items alike, so that any stats, total or size computed from it count only what the retailer can buy now. The
     * other brand carts are left out.
     */
    fun toBuyableCartData(
        cartData: CartDataWithCartProduct,
        brandCarts: List<BackInStockBrandCart>,
    ): CartDataWithCartProduct {
        val buyableItemsByBrandToken = brandCarts.associate { it.brandToken to it.buyableItems }
        val buyableBrandCarts = cartData.brandCarts.mapNotNull { brandCart ->
            buyableItemsByBrandToken[brandCart.brandToken?.toToken<BRAND>()]?.let { brandCart.copy(items = it) }
        }

        return cartData.copy(
            cartItems = buyableBrandCarts.flatMap { it.items },
            brandCarts = buyableBrandCarts,
        )
    }

    private fun withItemsMissingProductData(cartData: CartDataWithCartProduct): List<BrandCart> {
        val itemsMissingProductDataByBrandToken = cartData.itemsMissingProductData.groupBy { it.brandToken }
        return cartData.brandCarts.map { brandCart ->
            brandCart.copy(items = brandCart.items + itemsMissingProductDataByBrandToken[brandCart.brandToken].orEmpty())
        }
    }

    private fun findUnavailableCartItemTokens(
        cartData: CartDataWithCartProduct,
        brandCarts: List<BrandCart>,
    ): Set<Token<CART_ITEM>> {
        val availabilityChecks = brandCarts.flatMap { brandCart ->
            brandCart.items.map { it.toAvailabilityCheck() }
        }
        val (checkableItems, itemsMissingProductOrOption) = availabilityChecks.partition {
            it.productToken in cartData.products && it.productOptionToken in cartData.productOptions
        }
        val flaggedCartItemTokens = CartItemAvailabilityChecker.detectUnavailableReasons(
            items = checkableItems,
            cartProductsByProductToken = cartData.products,
            cartProductOptionsByProductOptionToken = cartData.productOptions,
            prepacksByToken = mapOf(),
        ).keys

        return flaggedCartItemTokens + itemsMissingProductOrOption.mapToSet { it.cartItemToken }
    }

    private fun findDropReason(
        brand: CartBrand,
        brandCart: BrandCart,
        availableCandidates: List<BackInStockCandidate>,
    ): Reason? = when {
        brandCart.state == BrandCart.State.SAVED_FOR_LATER -> Reason.SAVED_FOR_LATER
        brand.isOnVacation -> Reason.ON_VACATION
        availableCandidates.isEmpty() -> Reason.NO_AVAILABLE_CANDIDATE
        else -> null
    }
}
