package com.faire.carts.v2

import com.faire.carts.persistence.DbCartTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PurchaseOrderCartChecker @Inject constructor(
    private val transactor: Transactor,
) {
    fun isCartForPurchaseOrder(cartToken: Token<CART>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartTable) { cart ->
                addEq(cart.token, cartToken)
                project(cart.isForPurchaseOrder)
            }.uniqueResult() ?: false
        }
    }
}
