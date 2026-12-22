package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER

interface BrandPagePreviousOrdersChecker {
    /**
     * Whether the retailer has any product from the brand in its Buy It Again history.
     *
     * Semantics to reproduce (`BuyItAgainService.hasProductTokensForBrandWithOrderHistory`): this is
     * "does the retailer have at least one qualifying order item for the brand", with no query text and no date range.
     * It is NOT "has the retailer ever placed an order with the brand". An order item qualifies when:
     * - the order item is neither canceled nor in a pending state, and
     * - its product is PUBLISHED and FOR_SALE (sales-paused products do not count).
     *
     * Layout may count a product whose only matching option is SOFT_DELETED, because the replica does not filter
     * product options. `LayoutBuyItAgainRecommenderService` already ignores options.
     */
    fun hasPreviousOrders(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean
}
