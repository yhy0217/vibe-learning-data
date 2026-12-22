package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.CartItemIssueResolutionResult
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TesterPriceUpdateCartItemIssueResolver @Inject constructor(
    private val cartItemIssueResolverPriceFetcher: CartItemIssueResolverPriceFetcher,
) : SingleCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolutionResult? {
        val dbCartItem = dbCartItemIssue.cartItem
        if (!dbCartItem.includesTester || dbCartItem.productOption.hasTesters != true) return null
        val originalPrice = dbCartItem.testerPrice()

        val currentValue = cartItemIssueResolverPriceFetcher.fetchTesterPrice(session, dbCartItem) ?: return null

        dbCartItem.setIncludesTesterAndPrice(true, currentValue.amountCents)

        return CartItemIssueResolutionResult(
            resolutionType = ResolutionType.PRICE_UPDATED,
            metadata = CartItemIssueMetadata(originalTesterPrice = originalPrice),
        )
    }
}
