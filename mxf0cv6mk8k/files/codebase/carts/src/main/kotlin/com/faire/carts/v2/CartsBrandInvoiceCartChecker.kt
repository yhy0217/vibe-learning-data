package com.faire.carts.v2

import com.faire.carts.persistence.BrandInvoiceQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsBrandInvoiceCartChecker @Inject constructor(
    private val transactor: Transactor,
) : BrandInvoiceCartChecker {
    override fun isCartForBrandInvoice(cartToken: Token<CART>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandInvoiceQueries.existsForCart(session, cartToken)
        }
    }
}
