@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationTable
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.entities.DbProductLeadTimeTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductLeadTimeQueries {
    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeDeleted: Boolean = false,
    ): DbProductLeadTime? {
        return session.createYawnCriteria(DbProductLeadTimeTable) { productLeadTime ->
            addEq(productLeadTime.productToken, productToken)
            if (!includeDeleted) {
                addEq(productLeadTime.deleted, false)
            }
        }.uniqueResult()
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbProductLeadTime> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }
        return session.createYawnCriteria(DbProductLeadTimeTable) { productLeadTime ->
            addIn(productLeadTime.productToken, productTokens)
            addEq(productLeadTime.deleted, false)
        }.list().associateBy { it.productToken }
    }

    /**
     * Counts non-deleted [DbProductLeadTime] rows whose product has no active [DbCatalogProductCustomization] row.
     *
     * A lead-time override is only valid for a product with at least one active customization (enforced on the write
     * path by `ProductLeadTimeValidator`); this is the read-side safety net that surfaces drift from direct writes or
     * replication bugs.
     */
    fun countWithoutActiveCustomizations(session: ReadSession): Long {
        return withoutActiveCustomizationsCriteria(session).rowCount()
    }

    /**
     * A bounded sample of product tokens whose non-deleted [DbProductLeadTime] row has no active
     * [DbCatalogProductCustomization] row, for inclusion in alerting so the offending rows can be located.
     */
    fun findProductTokensWithoutActiveCustomizations(
        session: ReadSession,
        maxResults: Int,
    ): List<Token<PRODUCT>> {
        return withoutActiveCustomizationsCriteria(session)
            .maxResults(maxResults)
            .list()
            .map { it.productToken }
    }

    /**
     * Counts non-deleted [DbProductLeadTime] rows whose lower bound exceeds the upper bound. The source-of-truth table
     * enforces `lower <= upper` via a CHECK constraint, so this is a defensive backstop that catches drift should that
     * constraint ever be dropped or bypassed.
     */
    fun countWithLowerBoundExceedingUpperBound(session: ReadSession): Long {
        return withLowerBoundExceedingUpperBoundCriteria(session).rowCount()
    }

    /**
     * A bounded sample of product tokens whose non-deleted [DbProductLeadTime] row has a lower bound exceeding its
     * upper bound, for inclusion in alerting so the offending rows can be located.
     */
    fun findProductTokensWithLowerBoundExceedingUpperBound(
        session: ReadSession,
        maxResults: Int,
    ): List<Token<PRODUCT>> {
        return withLowerBoundExceedingUpperBoundCriteria(session)
            .maxResults(maxResults)
            .list()
            .map { it.productToken }
    }

    private fun withoutActiveCustomizationsCriteria(session: ReadSession) =
        session.createYawnCriteria(DbProductLeadTimeTable) { productLeadTime ->
            addEq(productLeadTime.deleted, false)
            addNotExists(
                DbCatalogProductCustomizationTable.forSubQuery(),
            ) { customization ->
                addEq(customization.productToken, productLeadTime.productToken)
                addEq(customization.active, true)
            }
        }

    private fun withLowerBoundExceedingUpperBoundCriteria(session: ReadSession) =
        session.createYawnCriteria(DbProductLeadTimeTable) { productLeadTime ->
            addEq(productLeadTime.deleted, false)
            val lowerBound = addIsNotNull(productLeadTime.lowerBoundLeadTimeDays)
            val upperBound = addIsNotNull(productLeadTime.upperBoundLeadTimeDays)
            addGt(lowerBound, upperBound)
        }
}

fun DbCatalogProduct.hasActiveCustomizations(): Boolean {
    return getActiveCustomizations().isNotEmpty()
}
