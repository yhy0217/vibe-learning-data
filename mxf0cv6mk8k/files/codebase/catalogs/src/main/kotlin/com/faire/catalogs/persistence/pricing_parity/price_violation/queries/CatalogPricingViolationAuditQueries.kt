package com.faire.catalogs.persistence.pricing_parity.price_violation.queries

import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolationTable
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType.DIRECT
import com.faire.proto.pricing_parity.ViolationState
import com.faire.yawn.query.YawnQueryOrder
import org.joda.time.DateTime

/**
 * The cool-down queries were executed locally against catalogs_prod; the matching set is hundreds
 * of brands, so 100k is chosen so completeness is not the risk.
 */
private const val DEFAULT_MAX_RESULTS = 100_000

@TagProductArea(ProductArea.PRICING_PARITY)
object CatalogPricingViolationAuditQueries :
    EntityWithTokenQueries<DbCatalogPricingViolationAudit, PRICING_VIOLATION_AUDIT>(
        DbCatalogPricingViolationAudit::class.java,
    ) {

    /**
     * Brand tokens of non-silent DIRECT audits that are unpaused and in [reviewStates].
     *
     * TemporaryWSPCoolDownChecker uses this for the ops-still-reviewing cool-down clause.
     * Capped at [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a
     * pagination API.
     */
    fun findNonSilentUnpausedBrandTokensByReviewStates(
        session: ReadSession,
        reviewStates: Collection<PricingReviewState>,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<BRAND>> {
        if (reviewStates.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            addEq(audits.isPausedInReviewQueue, false)
            addIn(audits.reviewState, reviewStates)
            project(audits.brandToken)
        }.distinct().maxResults(maxResults).set()
    }

    /**
     * Brand tokens of non-silent DIRECT audits created on or after [createdAtOnOrAfter], any review
     * state.
     *
     * TemporaryWSPCoolDownChecker uses this for the 90-day cool-down clause.
     * Capped at [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a
     * pagination API.
     */
    fun findNonSilentBrandTokensCreatedOnOrAfter(
        session: ReadSession,
        createdAtOnOrAfter: DateTime,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            addGe(audits.createdAt, createdAtOnOrAfter)
            project(audits.brandToken)
        }.distinct().maxResults(maxResults).set()
    }

    /**
     * Brand tokens of non-silent DIRECT audits in [reviewState] whose pricing was never verified and
     * whose deadline has not yet passed [deadlineAtOnOrAfter].
     *
     * TemporaryWSPCoolDownChecker uses this for the open brand-outreach deadline cool-down clause.
     * Capped at [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a
     * pagination API.
     */
    fun findNonSilentBrandTokensByReviewStateWithUnverifiedOpenDeadline(
        session: ReadSession,
        reviewState: PricingReviewState,
        deadlineAtOnOrAfter: DateTime,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            addEq(audits.reviewState, reviewState)
            addIsNull(audits.pricingVerifiedAt)
            addGe(audits.deadlineAt, deadlineAtOnOrAfter)
            project(audits.brandToken)
        }.distinct().maxResults(maxResults).set()
    }

    /**
     * Brand tokens of non-silent DIRECT audits in [reviewState] that still have at least one product
     * option price violation in [violationStates].
     *
     * TemporaryWSPCoolDownChecker uses this for the unresolved-violation cool-down clause.
     * Capped at [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a
     * pagination API.
     */
    fun findNonSilentBrandTokensByReviewStateWithViolationStates(
        session: ReadSession,
        reviewState: PricingReviewState,
        violationStates: Collection<ViolationState>,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<BRAND>> {
        if (violationStates.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            addEq(audits.reviewState, reviewState)
            addExists(
                DbCatalogProductOptionPriceViolationTable.forSubQuery(),
            ) { violations ->
                addEq(violations.pricingViolationAuditToken, nullable(audits.token))
                addIn(violations.violationState, violationStates)
            }
            project(audits.brandToken)
        }.distinct().maxResults(maxResults).set()
    }

    /**
     * Brand tokens of the non-silent DIRECT audits among [auditTokens].
     *
     * TemporaryWSPCoolDownChecker uses this to map undecided appeals onto cool-down brands.
     * Capped at [DEFAULT_MAX_RESULTS] as a safety bound for that temporary scan, not as a
     * pagination API.
     */
    fun findNonSilentBrandTokensByTokens(
        session: ReadSession,
        auditTokens: Collection<Token<PRICING_VIOLATION_AUDIT>>,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<BRAND>> {
        if (auditTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addIn(audits.token, auditTokens)
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            project(audits.brandToken)
        }.distinct().maxResults(maxResults).set()
    }

    fun findNonSilentDirectTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<PRICING_VIOLATION_AUDIT>> {
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.brandToken, brandToken)
            addEq(audits.isSilent, false)
            addEq(audits.verificationType, DIRECT)
            project(audits.token)
        }.maxResults(maxResults).set()
    }

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbCatalogPricingViolationAudit> {
        return session.createYawnCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.brandToken, brandToken)
            orderDesc(audits.createdAt)
            orderDesc(audits.token)
        }.maxResults(maxResults).list()
    }

    fun findTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<Token<PRICING_VIOLATION_AUDIT>> {
        return session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addEq(audits.brandToken, brandToken)
            orderDesc(audits.createdAt)
            orderDesc(audits.token)
            project(audits.token)
        }.maxResults(maxResults).list()
    }

    fun findBrandTokensUpdatedOnOrAfter(
        session: ReadSession,
        updatedAtOnOrAfter: DateTime,
        pageSize: Int,
    ): List<Token<BRAND>> {
        val brandTokens = linkedSetOf<Token<BRAND>>()
        session.createYawnProjectedCriteria(DbCatalogPricingViolationAuditTable) { audits ->
            addGe(audits.updatedAt, updatedAtOnOrAfter)
            project(audits.brandToken)
        }.doPaginated(
            pageSize = pageSize,
            orders = listOf(
                { YawnQueryOrder.asc(updatedAt) },
                { YawnQueryOrder.asc(brandToken) },
                { YawnQueryOrder.asc(token) },
            ),
        ) { page ->
            brandTokens.addAll(page)
        }
        return brandTokens.toList()
    }
}
