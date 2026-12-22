package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoice
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoice.Companion.TERMINAL_STATES
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandInvoiceItemTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INVOICE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

object BrandInvoiceQueries :
    EntityWithTokenQueries<DbCatalogBrandInvoice, BRAND_INVOICE>(DbCatalogBrandInvoice::class.java) {
    fun getPendingBrandInvoicesContainingProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        maxResults: Int,
    ): List<Token<BRAND_INVOICE>> {
        return getPendingBrandInvoices(
            session = session,
            productToken = productToken,
            maxResults = maxResults,
        )
    }

    fun getPendingBrandInvoicesContainingProductOptions(
        session: ReadSession,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        maxResults: Int,
    ): List<Token<BRAND_INVOICE>> {
        return getPendingBrandInvoices(
            session = session,
            productOptionTokens = productOptionTokens,
            maxResults = maxResults,
        )
    }

    private fun getPendingBrandInvoices(
        session: ReadSession,
        productToken: Token<PRODUCT>? = null,
        productOptionTokens: List<Token<PRODUCT_OPTION>>? = null,
        maxResults: Int,
    ): List<Token<BRAND_INVOICE>> {
        return session.createYawnProjectedCriteria(DbCatalogBrandInvoiceItemTable) { brandInvoiceItems ->
            val brandInvoices = join(brandInvoiceItems.brandInvoice)
            if (productToken != null) {
                addEq(brandInvoiceItems.productToken, productToken)
            }
            if (productOptionTokens != null) {
                addIn(brandInvoiceItems.productOptionToken, productOptionTokens)
            }
            addGt(brandInvoiceItems.quantity, 0L)
            addNotIn(brandInvoices.state, TERMINAL_STATES)
            project(brandInvoices.token)
        }.distinct().maxResults(maxResults).list()
    }
}
