package com.faire.carts.emulator

import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.event.TestEventBus
import com.faire.core.time.Clock
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CheckoutCartActionEmulator @Inject internal constructor(
    private val brandInvoiceDb: InMemoryBrandInvoiceDb,
    private val clock: Clock,
    private val eventBus: TestEventBus,
) {
    fun checkoutCart(
        retailerCart: TestCart,
        brandsToCheckout: Set<Token<BRAND>>,
        orderCartToken: Token<CART>,
        includeOnlySelectedItems: Boolean,
        cartItemTokens: Set<Token<CART_ITEM>>,
    ): TestCart? {
        if (brandInvoiceDb.isCartForBrandInvoice(retailerCart.token) || retailerCart.isForPurchaseOrder) {
            return null
        }

        val retailerToken = retailerCart.retailerToken
        val orderCart = TestCart(
            token = orderCartToken,
            retailerToken = retailerToken,
            active = false,
            createdAt = clock.currentDateTime(),
        )

        val (brandCartsToCheckout, remaining) = retailerCart.brandCarts
            .partition { brandCart -> brandsToCheckout.contains(brandCart.brandToken) }

        val isOrdered: ((TestCartItem) -> Boolean)? = when {
            cartItemTokens.isNotEmpty() -> { cartItem -> cartItem.token in cartItemTokens }
            includeOnlySelectedItems -> { cartItem -> cartItem.selected }
            else -> null
        }
        val (checkedOut, leftBehindBrandCarts) = splitBrandCartsToCheckout(
            retailerCart = retailerCart,
            brandCartsToCheckout = brandCartsToCheckout,
            isOrdered = isOrdered,
            deletedItemsFollowOrder = cartItemTokens.isNotEmpty(),
        )

        for (brandCart in checkedOut) {
            brandCart.cartToken = orderCart.token
            brandCart.checkedOutAt = clock.currentDateTime()
            brandCart.state = BrandCart.State.CHECKED_OUT

            eventBus.simulatePublish(brandCart.toCartsBrandCartEvent())
        }

        orderCart.brandCarts = checkedOut.toMutableList()
        retailerCart.brandCarts = (remaining + leftBehindBrandCarts).toMutableList()
        retailerCart.version += 1

        if (retailerToken != null) {
            eventBus.simulatePublish(
                RecalculateBrandCartReviewAlertBannersEvent(
                    retailerToken = retailerToken,
                    affectedCartToken = orderCart.token,
                    affectedBrandTokens = brandsToCheckout,
                    affectedUserTokens = setOf(),
                    requestedByUserTokensByUserToken = mapOf(),
                    brandTokensByUserToken = mapOf(),
                ),
            )
        }

        return orderCart
    }

    /**
     * Splits the brand carts being checked out into the ones moving to the order cart and the ones left behind in
     * the retailer's cart. A brand cart with no ordered item is left alone entirely, and deleted items move only
     * with a brand cart that has an ordered item, matching what CartCheckoutProcessor does.
     */
    private fun splitBrandCartsToCheckout(
        retailerCart: TestCart,
        brandCartsToCheckout: List<TestBrandCart>,
        isOrdered: ((TestCartItem) -> Boolean)?,
        deletedItemsFollowOrder: Boolean,
    ): SplitBrandCarts {
        if (isOrdered == null) {
            return SplitBrandCarts(checkedOut = brandCartsToCheckout, leftBehindInCart = listOf())
        }

        val (withOrderedItems, withoutOrderedItems) = brandCartsToCheckout
            .partition { brandCart -> brandCart.cartItems.any(isOrdered) }
        val leftBehindBrandCarts = withOrderedItems.mapNotNull { brandCart ->
            splitLeftBehindItems(retailerCart, brandCart) { cartItem ->
                isOrdered(cartItem) || (deletedItemsFollowOrder && cartItem.quantity == 0L)
            }
        }

        return SplitBrandCarts(
            checkedOut = withOrderedItems,
            leftBehindInCart = withoutOrderedItems + leftBehindBrandCarts,
        )
    }

    private data class SplitBrandCarts(
        val checkedOut: List<TestBrandCart>,
        val leftBehindInCart: List<TestBrandCart>,
    )

    /**
     * Moves the brand cart's items that are not checked out onto a new active brand cart that stays in the
     * retailer's cart, so they are not carried into the order cart. Returns null when every item is checked out.
     */
    private fun splitLeftBehindItems(
        retailerCart: TestCart,
        brandCart: TestBrandCart,
        isCheckedOut: (TestCartItem) -> Boolean,
    ): TestBrandCart? {
        val leftBehindItems = brandCart.cartItems.filterNot(isCheckedOut)
        if (leftBehindItems.isEmpty()) {
            return null
        }
        brandCart.cartItems.removeAll(leftBehindItems)

        val brandCartStayingInCart = TestBrandCart(
            token = Token.generate(),
            brandToken = brandCart.brandToken,
            cartToken = retailerCart.token,
            retailerToken = brandCart.retailerToken,
            state = brandCart.state,
            savedForLater = brandCart.savedForLater,
            lastItemAddedAt = leftBehindItems.maxOf { it.addedToCartAt },
            lastUpdatedByRetailerAt = clock.currentDateTime(),
            fulfilledByFaireBenefitsType = brandCart.fulfilledByFaireBenefitsType,
        )
        brandCartStayingInCart.cartItems.addAll(leftBehindItems)

        return brandCartStayingInCart
    }
}
