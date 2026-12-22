package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.CART
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandInvoiceQueries : EntityWithTokenQueries<DbBrandInvoice, BRAND_INVOICE>(
    DbBrandInvoice::class.java,
) {
    fun existsForCart(session: ReadSession, cartToken: Token<CART>): Boolean {
        return session.createYawnCriteria(DbBrandInvoiceTable) { brandInvoices ->
            addEq(brandInvoices.cartToken, cartToken)
        }.exists()
    }
}
