package com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppealTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import org.joda.time.DateTime

private const val BRAND_IN_CHUNK_SIZE = 500

/** Queries for [DbCatalogMsrpViolationAppeal] rows. */
@TagProductArea(ProductArea.PRICING_PARITY)
object MsrpViolationAppealQueries :
    EntityWithTokenQueries<DbCatalogMsrpViolationAppeal, MSRP_REVIEW_AUDIT_APPEAL>(
        DbCatalogMsrpViolationAppeal::class.java,
    ) {

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbCatalogMsrpViolationAppeal> {
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
            orderDesc(appeals.createdAt)
            orderDesc(appeals.token)
        }.maxResults(maxResults).list()
    }

    fun findByBrandTokenPaginated(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbCatalogMsrpViolationAppeal> {
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf(
                { YawnQueryOrder.desc(createdAt) },
                { YawnQueryOrder.desc(token) },
            ),
            uniqueColumn = { token },
        )
    }

    /**
     * Of [brandTokens], those with at least one open (undecided) appeal — an appeal whose `decision`
     * is still null. Used to pause the standard enforcement reminder cadence while an appeal is under
     * review. Returns an empty set without issuing SQL when [brandTokens] is empty.
     */
    fun findBrandTokensWithOpenAppeal(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addIn(appeals.brandToken, brandTokens)
            addIsNull(appeals.decision)
            project(appeals.brandToken)
        }.set()
    }

    /**
     * For each brand in [brandTokens] that has at least one open (undecided) appeal, the earliest
     * open-appeal submission time (`MIN(created_at)`). Brands with no open appeal are absent from
     * the result. Used by the brand-wide downrank shield so every candidate row for a brand shares
     * one appeal timestamp rather than walking price → feedback → appeal. Earliest (`MIN`) is
     * required while duplicate open appeals are still possible (the unique index lands in V1-9).
     * Aggregated in SQL, one row per brand, with the brand IN list chunked at [BRAND_IN_CHUNK_SIZE].
     * Returns an empty map without issuing SQL when [brandTokens] is empty.
     */
    fun findOpenAppealSubmittedAtByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, DateTime> =
        brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
                addIn(appeals.brandToken, chunk)
                addIsNull(appeals.decision)
                project(
                    MsrpViolationAppealQueries_BrandOpenAppealSubmittedAtProjection.create(
                        brandToken = YawnProjections.groupBy(appeals.brandToken),
                        submittedAt = YawnProjections.min(appeals.createdAt),
                    ),
                )
            }.list()
        }.associate { it.brandToken to it.submittedAt }

    fun hasOpenAppeal(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
            addIsNull(appeals.decision)
        }.exists()
    }

    fun hasRejectedAppeal(session: ReadSession, brandToken: Token<BRAND>): Boolean =
        session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
            addEq(appeals.decision, CatalogMsrpAppealDecision.REJECTED)
        }.exists()

    fun findDecidedWithoutEmailSent(
        session: ReadSession,
        decidedAfter: DateTime,
        limit: Int,
    ): List<DbCatalogMsrpViolationAppeal> {
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addIsNotNull(appeals.decision)
            addIsNull(appeals.decisionEmailSentAt)
            addGe(appeals.decidedAt, decidedAfter)
            orderAsc(appeals.decidedAt)
            orderAsc(appeals.token)
        }.maxResults(limit).list()
    }

    fun findDecidedWithoutEmailSentByBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        decidedAfter: DateTime,
    ): List<DbCatalogMsrpViolationAppeal> {
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
            addIsNotNull(appeals.decision)
            addIsNull(appeals.decisionEmailSentAt)
            addGe(appeals.decidedAt, decidedAfter)
            orderAsc(appeals.decidedAt)
            orderAsc(appeals.token)
        }.list()
    }

    /**
     * Of [brandTokens], those with at least one appeal whose decision-outcome email was sent at or after
     * [since]. Used to coordinate the recurring post-deadline reminder with the appeal-decision emails so a
     * brand just emailed about an appeal outcome isn't also sent the generic still-downranked reminder for
     * the same products.
     */
    fun findBrandTokensWithDecisionEmailSentSince(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        since: DateTime,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addIn(appeals.brandToken, brandTokens)
            addGe(appeals.decisionEmailSentAt, since)
        }.list().mapToSet { it.brandToken }
    }

    /** The brand's appeals on any of [feedbackTokens], newest first. */
    fun findRefsByBrandTokenAndFeedbackTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        feedbackTokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
    ): List<FeedbackAppealRef> {
        if (feedbackTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCatalogMsrpViolationAppealTable) { appeals ->
            addEq(appeals.brandToken, brandToken)
            addIn(appeals.mispricingResolutionFeedbackToken, feedbackTokens)
            orderDesc(appeals.createdAt)
            orderDesc(appeals.token)
            project(
                MsrpViolationAppealQueries_FeedbackAppealRefProjection.create(
                    feedbackToken = appeals.mispricingResolutionFeedbackToken,
                    appealToken = appeals.token,
                    createdAt = appeals.createdAt,
                    decision = appeals.decision,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class FeedbackAppealRef(
        val feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        val appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        val createdAt: DateTime,
        val decision: CatalogMsrpAppealDecision?,
    )

    @YawnProjection
    internal data class BrandOpenAppealSubmittedAt(
        val brandToken: Token<BRAND>,
        val submittedAt: DateTime,
    )
}
