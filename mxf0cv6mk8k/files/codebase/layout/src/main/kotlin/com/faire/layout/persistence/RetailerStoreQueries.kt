package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proximity_insight.StorefrontH3CellResolver.DataLoader.Companion.MAX_STORE_ROWS_PER_QUERY
import com.faire.yawn.project.YawnProjection

private val logger = Logger.getLogger(ProductArea.BRAND_PAGE)
private val slowLogger = SlowLogger(logger)

internal object RetailerStoreQueries :
    EntityWithTokenQueries<DbRetailerStore, RETAILER_STORE>(DbRetailerStore::class.java) {

    /**
     * Every replicated store row for [retailerTokens], deleted rows included. Callers that only want a retailer's
     * active storefronts filter on [RetailerStoreLocationRow.deleted] themselves, so that the rule lives in one place
     * rather than in each caller's criteria.
     */
    fun findStoreLocationRowsByRetailerTokens(
        session: ReadSession,
        retailerTokens: Set<Token<RETAILER>>,
    ): List<RetailerStoreLocationRow> {
        if (retailerTokens.isEmpty()) return listOf()

        return retailerTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            val rows = session.createYawnProjectedCriteria(DbRetailerStoreTable) { stores ->
                addIn(stores.retailerToken, chunk)
                orderAsc(stores.token)
                project(
                    RetailerStoreQueries_RetailerStoreLocationRowProjection.create(
                        retailerToken = stores.retailerToken,
                        deleted = stores.deleted,
                        storefrontAddressToken = stores.storefrontAddressToken,
                    ),
                )
            }.maxResults(MAX_STORE_ROWS_PER_QUERY + 1).list()

            if (rows.size > MAX_STORE_ROWS_PER_QUERY) {
                slowLogger.error(
                    key = "storefront-store-row-cap-exceeded",
                    messageSupplier = {
                        "storefront store read exceeded the row cap; the read is truncated and some retailers' " +
                            "cells are short"
                    },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "rowCap" to MAX_STORE_ROWS_PER_QUERY,
                            "chunkSize" to chunk.size,
                        )
                    },
                )
            }
            rows
        }
    }

    @YawnProjection
    data class RetailerStoreLocationRow(
        val retailerToken: Token<RETAILER>,
        val deleted: Boolean,
        val storefrontAddressToken: Token<ADDRESS>?,
    )
}
