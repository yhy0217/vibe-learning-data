package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductWebBridgeCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal abstract class IndexedProductStateCalculatorsTestBase {
    @Inject
    protected lateinit var transactor: Transactor

    protected fun IndexedProductStateCalculator.calculateProduct(
        productToken: Token<PRODUCT>,
    ): IndexableUpdateProduct {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            this.calculate(session, dbProduct)
        }
    }

    protected fun IndexedProductWebBridgeCalculator.calculate(
        productToken: Token<PRODUCT>,
    ): WebBridgeIndexableUpdateProduct = calculateProduct(productToken) as WebBridgeIndexableUpdateProduct
}
