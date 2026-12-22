package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads each product option's recorded fulfillment strategy, defaulting to
 * [ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND] when no row exists.
 */
internal interface ProductOptionFulfillmentStrategyReader {
    fun findStrategyByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy>
}

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class RealProductOptionFulfillmentStrategyReader @Inject constructor() : ProductOptionFulfillmentStrategyReader {
    override fun findStrategyByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> =
        ProductOptionFulfillmentStrategyQueries.findStrategyByOptionTokens(session, tokens)
}
