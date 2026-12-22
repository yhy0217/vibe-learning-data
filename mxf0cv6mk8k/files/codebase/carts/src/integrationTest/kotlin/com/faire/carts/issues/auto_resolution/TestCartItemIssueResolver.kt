package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.test.ResettableFake
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TestCartItemIssueResolver @Inject constructor() :
    CartItemIssueResolver.SingleCartItemIssueResolver,
    CartItemIssueResolver.PrepackCartItemIssueResolver,
    ResettableFake {
    private val tokensToFailOn: MutableSet<Token<CART_ITEM>> = mutableSetOf()
    private var reasonToFailOn: CartItemIssue.Reason? = null
    private var quantityToSet: Long = 0L
    private var resolutionTypeOverride: ResolutionType? = null

    override fun tryResolve(session: WriteSession, dbCartItemIssue: DbCartItemIssue): CartItemIssueResolver.CartItemIssueResolutionResult? {
        if (shouldFailOnReason(session, dbCartItemIssue) || dbCartItemIssue.cartItem.token in tokensToFailOn) {
            return null
        }

        val originalQuantity = dbCartItemIssue.cartItem.quantity

        dbCartItemIssue.cartItem.updateQuantity(quantityToSet)

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = resolutionTypeOverride ?: ResolutionType.TEST_ONLY,
            metadata = CartItemIssueMetadata(originalQuantity = originalQuantity),
        )
    }

    override fun tryResolvePrepack(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
        prepackToken: Token<PREPACK>,
        dbPrepackCartItems: List<DbCartItem>,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        val originalQuantity = dbPrepackCartItems.sumOf { it.quantity }
        for (dbCartItem in dbPrepackCartItems) {
            if (shouldFailOnReason(session, dbCartItemIssue) || dbCartItem.token in tokensToFailOn) return null

            dbCartItem.updateQuantity(quantityToSet)
        }

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = resolutionTypeOverride ?: ResolutionType.TEST_ONLY,
            metadata = CartItemIssueMetadata(originalQuantity = originalQuantity),
        )
    }

    override fun reset() {
        tokensToFailOn.clear()
        reasonToFailOn = null
        quantityToSet = 0L
        resolutionTypeOverride = null
    }

    fun failOnToken(token: Token<CART_ITEM>) {
        tokensToFailOn.add(token)
    }

    fun setReasonToFailOn(reason: CartItemIssue.Reason) {
        reasonToFailOn = reason
    }

    fun setQuantityForUpdate(quantity: Long) {
        quantityToSet = quantity
    }

    fun setResolutionType(resolutionType: ResolutionType) {
        resolutionTypeOverride = resolutionType
    }

    private fun shouldFailOnReason(session: WriteSession, dbCartItemIssue: DbCartItemIssue): Boolean {
        return reasonToFailOn != null && dbCartItemIssue.reason == reasonToFailOn
    }
}
