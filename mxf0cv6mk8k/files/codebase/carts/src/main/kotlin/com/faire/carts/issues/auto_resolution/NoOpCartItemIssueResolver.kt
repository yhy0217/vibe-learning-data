package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.PrepackCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NoOpCartItemIssueResolver @Inject constructor() : SingleCartItemIssueResolver, PrepackCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        return CartItemIssueResolver.CartItemIssueResolutionResult(resolutionType = ResolutionType.NO_OP, metadata = null)
    }

    override fun tryResolvePrepack(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
        prepackToken: Token<PREPACK>,
        dbPrepackCartItems: List<DbCartItem>,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        return CartItemIssueResolver.CartItemIssueResolutionResult(resolutionType = ResolutionType.NO_OP, metadata = null)
    }
}
