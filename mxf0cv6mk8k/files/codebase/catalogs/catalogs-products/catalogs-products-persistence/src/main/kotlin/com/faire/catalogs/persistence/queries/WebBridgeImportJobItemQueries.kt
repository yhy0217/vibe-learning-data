package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItem
import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItemTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB_ITEM
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

/**
 * Provides queries for [DbCatalogWebBridgeImportJobItem].
 */
object WebBridgeImportJobItemQueries :
    EntityWithTokenQueries<DbCatalogWebBridgeImportJobItem, WEB_BRIDGE_IMPORT_JOB_ITEM>(
        DbCatalogWebBridgeImportJobItem::class.java,
    ) {

    /**
     * Returns the token of the most recently created web-bridge import job that imported [productToken],
     * or null if the product was not web-bridge imported. See [findImportJobTokenByProductTokens] to
     * resolve several products in one query.
     */
    fun findImportJobTokenByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Token<WEB_BRIDGE_IMPORT_JOB>? {
        return findImportJobTokenByProductTokens(session, listOf(productToken))[productToken]
    }

    /**
     * Returns the token of the most recently created web-bridge import job for each of [productTokens].
     *
     * A product may be referenced by several import-job items; the one with the latest createdAt wins.
     * createdAt has second granularity, so when a product's newest items share the same second the winner
     * among them is arbitrary. Product tokens with no import-job item are absent from the returned map.
     *
     * The winner is selected in memory from a single indexed read per product; the table is indexed only
     * by product token, so a SQL max-createdAt subquery would re-scan each product's items instead of
     * reading them once.
     */
    fun findImportJobTokenByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<WEB_BRIDGE_IMPORT_JOB>> {
        if (productTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogWebBridgeImportJobItemTable) { jobItem ->
            addIn(jobItem.productToken, productTokens)
            project(YawnProjections.triple(jobItem.productToken, jobItem.importJobToken, jobItem.createdAt))
        }
            .list()
            .groupBy { checkNotNull(it.first) }
            .mapValues { (_, items) -> items.maxBy { it.third }.second }
    }
}
