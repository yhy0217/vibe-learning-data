package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.persistence.WriteSession

internal sealed interface CartItemIssueResolver {
    /**
     * Represents the result of attempting to resolve a cart item issue.
     * Contains the resolution type and metadata about the original state before resolution.
     */
    data class CartItemIssueResolutionResult(
        val resolutionType: ResolutionType,
        val metadata: CartItemIssueMetadata?,
    )
    /**
     * Defines a strategy for auto-resolving issues on a single cart item.
     * Implementations should perform mutations using the provided [WriteSession].
     */
    interface SingleCartItemIssueResolver : CartItemIssueResolver {
        fun tryResolve(
            session: WriteSession,
            dbCartItemIssue: DbCartItemIssue,
        ): CartItemIssueResolutionResult?
    }

    /**
     * Defines a strategy for auto-resolving issues on cart items that are part of a product pack (e.g. prepacks).
     * Implementations should perform mutations using the provided [WriteSession].
     */
    interface PrepackCartItemIssueResolver : CartItemIssueResolver {
        fun tryResolvePrepack(
            session: WriteSession,
            dbCartItemIssue: DbCartItemIssue,
            prepackToken: Token<PREPACK>,
            dbPrepackCartItems: List<DbCartItem>,
        ): CartItemIssueResolutionResult?
    }
}
