package com.faire.catalogs.persistence.pricing_parity.price_violation.queries

import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppealTable
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

/**
 * The cool-down queries were executed locally against catalogs_prod; the matching set is hundreds
 * of brands, so 100k is chosen so completeness is not the risk.
 */
private const val DEFAULT_MAX_RESULTS = 100_000

@TagProductArea(ProductArea.PRICING_PARITY)
object CatalogPricingViolationAuditAppealQueries :
    EntityWithTokenQueries<DbCatalogPricingViolationAuditAppeal, PRICING_VIOLATION_AUDIT_APPEAL>(
        DbCatalogPricingViolationAuditAppeal::class.java,
    ) {

    /**
     * Audit tokens of appeals that are still awaiting an admin decision.
     *
     * TemporaryWSPCoolDownChecker uses this for the undecided-appeal cool-down clause. Capped at
     * [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a pagination API.
     */
    fun findAuditTokensWithUndecidedAppeal(
        session: ReadSession,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<PRICING_VIOLATION_AUDIT>> {
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditAppealTable) { appeals ->
            addIsNull(appeals.appealDecision)
            project(appeals.pricingViolationAuditToken)
        }.distinct().maxResults(maxResults).set()
    }

    fun findByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
        maxResults: Int,
    ): List<DbCatalogPricingViolationAuditAppeal> {
        return session.createYawnCriteria(DbCatalogPricingViolationAuditAppealTable) { appeals ->
            addEq(appeals.pricingViolationAuditToken, pricingViolationAuditToken)
            orderDesc(appeals.createdAt)
            orderDesc(appeals.token)
        }.maxResults(maxResults).list()
    }

    fun findByPricingViolationAuditTokens(
        session: ReadSession,
        pricingViolationAuditTokens: Set<Token<PRICING_VIOLATION_AUDIT>>,
        maxResults: Int,
    ): List<DbCatalogPricingViolationAuditAppeal> {
        if (pricingViolationAuditTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogPricingViolationAuditAppealTable) { appeals ->
            addIn(appeals.pricingViolationAuditToken, pricingViolationAuditTokens)
            orderDesc(appeals.createdAt)
            orderDesc(appeals.token)
        }.maxResults(maxResults).list()
    }
}
