package com.faire.catalogs.persistence.pricing_parity.downrank.queries

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignalTable
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnQueryOrder

private const val TOKEN_IN_CHUNK_SIZE = 500
private const val FULL_SCAN_PAGE_SIZE = 500

@TagProductArea(ProductArea.PRICING_PARITY)
object PricingDownrankProductSignalQueries :
    EntityQueries<DbPricingDownrankProductSignal>(DbPricingDownrankProductSignal::class.java) {

    fun findAll(session: ReadSession): List<DbPricingDownrankProductSignal> {
        return buildList {
            session.createYawnCriteria(DbPricingDownrankProductSignalTable) {
            }.doPaginated(
                pageSize = FULL_SCAN_PAGE_SIZE,
                orders = listOf { YawnQueryOrder.asc(id) },
            ) { page ->
                addAll(page)
            }
        }
    }

    fun findByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): List<DbPricingDownrankProductSignal> {
        if (brandTokens.isEmpty()) return listOf()
        return brandTokens.chunked(TOKEN_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbPricingDownrankProductSignalTable) { signals ->
                addIn(signals.brandToken, chunk)
            }.list()
        }
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<DbPricingDownrankProductSignal> {
        if (productTokens.isEmpty()) return listOf()
        return productTokens.chunked(TOKEN_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbPricingDownrankProductSignalTable) { signals ->
                addIn(signals.productToken, chunk)
            }.list()
        }
    }

    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbPricingDownrankProductSignal> {
        return session.createYawnCriteria(DbPricingDownrankProductSignalTable) { signals ->
            addEq(signals.productToken, productToken)
        }.list()
    }

    fun findBySignal(
        session: ReadSession,
        signal: PricingDownrankSignal,
    ): List<DbPricingDownrankProductSignal> {
        return buildList {
            session.createYawnCriteria(DbPricingDownrankProductSignalTable) { signals ->
                addEq(signals.downrankSignalId, signal.id)
            }.doPaginated(
                pageSize = FULL_SCAN_PAGE_SIZE,
                orders = listOf { YawnQueryOrder.asc(id) },
            ) { page ->
                addAll(page)
            }
        }
    }
}
