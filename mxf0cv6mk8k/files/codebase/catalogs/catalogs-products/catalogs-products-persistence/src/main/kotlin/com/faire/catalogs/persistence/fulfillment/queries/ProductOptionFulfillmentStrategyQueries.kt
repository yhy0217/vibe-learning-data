package com.faire.catalogs.persistence.fulfillment.queries

import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy

// Bounds the option-token `IN` list so an operator-set backfill batch cannot build an unbounded query.
// 1_000 matches the option-token chunk size used by ProductOptionInventoryUnitQueries.
private const val OPTION_TOKEN_IN_CHUNK_SIZE = 1_000

object ProductOptionFulfillmentStrategyQueries :
    EntityQueries<DbCatalogProductOptionFulfillmentStrategy>
    (DbCatalogProductOptionFulfillmentStrategy::class.java) {

    fun findByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOptionFulfillmentStrategy> {
        if (tokens.isEmpty()) return listOf()

        return tokens.chunked(OPTION_TOKEN_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbCatalogProductOptionFulfillmentStrategyTable) { entity ->
                addIn(entity.productOptionToken, chunk)
            }.list()
        }
    }

    fun findStrategyByOptionTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> {
        val dbStrategies = findByOptionTokens(session, tokens).associateBy { it.productOptionToken }
        return tokens.associateWith { token ->
            dbStrategies[token]?.fulfillmentStrategy ?: ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
        }
    }
}
