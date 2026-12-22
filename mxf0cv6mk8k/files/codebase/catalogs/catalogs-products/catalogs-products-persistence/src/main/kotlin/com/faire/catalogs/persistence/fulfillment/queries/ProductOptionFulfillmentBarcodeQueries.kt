package com.faire.catalogs.persistence.fulfillment.queries

import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcode
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentBarcodeTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED

object ProductOptionFulfillmentBarcodeQueries :
    EntityQueries<DbCatalogProductOptionFulfillmentBarcode>
    (DbCatalogProductOptionFulfillmentBarcode::class.java) {

    fun findByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOptionFulfillmentBarcode> {
        if (tokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentBarcodeTable) { entity ->
            addIn(entity.productOptionToken, tokens)
        }.list()
    }

    /**
     * Returns the barcodes from [fulfillmentBarcodes] that another non-soft-deleted product option of
     * [brandToken] already uses. Options other than [productOptionToken] are checked.
     *
     * Returns at most [maxResults] distinct barcodes, or an empty list without querying when
     * [fulfillmentBarcodes] is empty.
     */
    fun findConflictingFulfillmentBarcodesForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentBarcodes: Collection<String>,
        productOptionToken: Token<PRODUCT_OPTION>,
        maxResults: Int,
    ): List<String> {
        if (fulfillmentBarcodes.isEmpty()) return listOf()

        return session.createYawnProjectedCriteria(DbCatalogProductOptionFulfillmentBarcodeTable) { entity ->
            val option = join(entity.productOption)
            addEq(entity.brandToken, brandToken)
            addIn(entity.fulfillmentBarcode, fulfillmentBarcodes)
            addNotEq(entity.productOptionToken, productOptionToken)
            addNotEq(option.states.lifecycleState, SOFT_DELETED)
            project(entity.fulfillmentBarcode)
        }.distinct().maxResults(maxResults).list()
    }
}
