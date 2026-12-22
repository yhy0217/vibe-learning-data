package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RemoveTesterCartItemIssueResolver @Inject constructor() : SingleCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        dbCartItemIssue.cartItem.removeTester()
        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.TESTER_REMOVED,
            metadata = CartItemIssueMetadata(),
        )
    }
}
