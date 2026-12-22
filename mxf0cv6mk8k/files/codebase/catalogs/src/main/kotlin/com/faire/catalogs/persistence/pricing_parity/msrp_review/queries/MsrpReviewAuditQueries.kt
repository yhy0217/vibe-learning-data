package com.faire.catalogs.persistence.pricing_parity.msrp_review.queries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries.CycleIssueRowFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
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

object MsrpReviewAuditQueries :
    EntityWithTokenQueries<DbMsrpReviewAudit, MSRP_REVIEW_AUDIT>(DbMsrpReviewAudit::class.java) {
    /**
     * Returns the subset of [brandTokens] that own a [DbMsrpReviewAudit] whose state is in [states].
     *
     * Returns an empty set without issuing SQL when [brandTokens] or [states] is empty so callers
     * can pass an unfiltered input without paying for a round-trip on the empty path.
     */
    fun findBrandTokensByStates(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        states: Set<MsrpReviewAuditState>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty() || states.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbMsrpReviewAuditTable) { audits ->
            addIn(audits.brandToken, brandTokens)
            addIn(audits.state, states)
            project(audits.brandToken)
        }.set()
    }

    /**
     * The audits owned by [brandTokens] whose state is in [states], optionally restricted to a
     * given [isPaused] value. Passing `isPaused = null` applies no filtering on paused state.
     *
     * Returns an empty list when [brandTokens] or [states] is empty.
     */
    fun findByBrandTokensAndStates(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        states: Set<MsrpReviewAuditState>,
        isPaused: Boolean? = null,
    ): List<DbMsrpReviewAudit> {
        if (brandTokens.isEmpty() || states.isEmpty()) return listOf()
        return session.createYawnCriteria(DbMsrpReviewAuditTable) { audits ->
            addIn(audits.brandToken, brandTokens)
            addIn(audits.state, states)
            if (isPaused != null) addEq(audits.isPaused, isPaused)
        }.list()
    }

    /**
     * The audit tokens per brand for the given [brandTokens] whose [MsrpReviewAuditState] is in
     * [states], each brand's list sorted by `created_at` ascending (oldest first), each row tagged
     * with its audit [MsrpReviewAuditState] so callers can categorize without a second query. Brands with no matching
     * audit are absent from the result map.
     *
     * This query stays a generic state-set primitive — it deliberately does not bake in a
     * definition of "in-review" / "open" / etc. Callers ask for the states they care about and
     * partition the result in memory.
     *
     * Returns an empty map without issuing SQL when [brandTokens] or [states] is empty.
     */
    fun findAuditTokensByBrandsAndStates(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        states: Set<MsrpReviewAuditState>,
    ): Map<Token<BRAND>, List<BrandAuditTokenAndState>> {
        if (brandTokens.isEmpty() || states.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewAuditTable) { audits ->
            addIn(audits.brandToken, brandTokens)
            addIn(audits.state, states)
            orderAsc(audits.createdAt)
            project(
                MsrpReviewAuditQueries_BrandAuditTokenAndStateProjection.create(
                    brandToken = audits.brandToken,
                    auditToken = audits.token,
                    state = audits.state,
                ),
            )
        }.list().groupBy { it.brandToken }
    }

    /**
     * Token-only projection of audits eligible for MSRP review output writeback at
     * [reviewsCompletedBefore]: `REVIEWS_COMPLETED`, unpaused, not yet `ready_for_brand_at`, and
     * past the output cool-off window.
     */
    fun findAuditTokensEligibleForOutput(
        session: ReadSession,
        reviewsCompletedBefore: DateTime,
    ): List<Token<MSRP_REVIEW_AUDIT>> {
        return session.createYawnProjectedCriteria(DbMsrpReviewAuditTable) { audits ->
            addEq(audits.state, MsrpReviewAuditState.REVIEWS_COMPLETED)
            addEq(audits.isPaused, false)
            addIsNull(audits.readyForBrandAt)
            addLe(audits.reviewsCompletedAt, reviewsCompletedBefore)
            project(audits.token)
        }.list()
    }

    /**
     * Returns the latest `READY_FOR_BRAND` audit owned by [filter]'s brand whose reviewed items
     * include a price matching [filter], optionally bounded to audits ready on or before
     * [readyForBrandAtOnOrBefore] (so closed cycles do not adopt later reviews). Ordered by
     * `ready_for_brand_at DESC, audit.token DESC` with `LIMIT 1`.
     */
    fun findLatestReadyForBrandByCycleIssueFilter(
        session: ReadSession,
        filter: CycleIssueRowFilter,
        readyForBrandAtOnOrBefore: DateTime?,
    ): ReadyForBrandAudit? {
        return session.createYawnProjectedCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            val reviewItem = join(itemOptions.reviewItem)
            val audit = join(reviewItem.audit)
            val price = join(itemOptions.productUniversePrice)
            addEq(audit.brandToken, filter.brandToken)
            addEq(audit.state, MsrpReviewAuditState.READY_FOR_BRAND)
            val nonNullReadyForBrandAt = addIsNotNull(audit.readyForBrandAt)
            if (readyForBrandAtOnOrBefore != null) {
                addLe(nonNullReadyForBrandAt, readyForBrandAtOnOrBefore)
            }
            ProductUniverseCycleIssueQueries.addCycleIssueRowFilter(this, price, filter)
            orderDesc(nonNullReadyForBrandAt)
            orderDesc(audit.token)
            project(
                MsrpReviewAuditQueries_ReadyForBrandAuditProjection.create(
                    auditToken = audit.token,
                    readyForBrandAt = nonNullReadyForBrandAt,
                ),
            )
        }.maxResults(1).list().firstOrNull()
    }

    /**
     * The latest `ready_for_brand_at` per brand among [brandTokens] for audits in
     * [MsrpReviewAuditState.READY_FOR_BRAND] with a non-null `ready_for_brand_at`. Used by the enqueue task's
     * brand-eligibility filter to honor the post-audit cool-off window. Brands with no such audit
     * are absent from the result map.
     *
     * Returns an empty map without issuing SQL when [brandTokens] is empty.
     */
    fun findReadyForBrandAtByBrands(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, DateTime> {
        if (brandTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewAuditTable) { audits ->
            addIn(audits.brandToken, brandTokens)
            addEq(audits.state, MsrpReviewAuditState.READY_FOR_BRAND)
            val nonNullReadyForBrandAt = addIsNotNull(audits.readyForBrandAt)
            project(
                MsrpReviewAuditQueries_BrandReadyForBrandAtProjection.create(
                    brandToken = YawnProjections.groupBy(audits.brandToken),
                    readyForBrandAt = YawnProjections.max(nonNullReadyForBrandAt),
                ),
            )
        }.list().associate { it.brandToken to it.readyForBrandAt }
    }

    /**
     * Returns a paginated slice of all audits, ordered so escalated audits always appear first.
     * Within each escalation group, audits are ordered by `created_at DESC, token DESC` for stable
     * pagination. Filters are applied only when provided; an empty [states] set is treated as
     * "no state filter".
     */
    fun findPaginated(
        session: ReadSession,
        brandToken: Token<BRAND>? = null,
        states: Set<MsrpReviewAuditState> = setOf(),
        isPaused: Boolean? = null,
        hasEscalatedItems: Boolean? = null,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbMsrpReviewAudit> {
        // listWithTotalResults runs two queries: a total-count and the page fetch. When no filters
        // are supplied this admin queue lists every audit, so the count has no predicate to bound it
        // and is an unavoidable full table scan that no index can serve. Index checking is disabled
        // only to allow that count; the page fetch is unaffected because its ORDER BY matches
        // idx_has_escalated_items__created_at__token, so it reads just one page via that index
        // rather than scanning the table.
        return session.withoutIndexChecking {
            createYawnCriteria(DbMsrpReviewAuditTable) { audits ->
                if (brandToken != null) addEq(audits.brandToken, brandToken)
                if (states.isNotEmpty()) addIn(audits.state, states)
                if (isPaused != null) addEq(audits.isPaused, isPaused)
                if (hasEscalatedItems != null) addEq(audits.hasEscalatedItems, hasEscalatedItems)
            }.listWithTotalResults(
                page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
                orders = listOf(
                    { YawnQueryOrder.desc(this.hasEscalatedItems) },
                    { YawnQueryOrder.desc(createdAt) },
                    { YawnQueryOrder.desc(token) },
                ),
                uniqueColumn = { token },
            )
        }
    }

    @YawnProjection
    data class BrandAuditTokenAndState(
        val brandToken: Token<BRAND>,
        val auditToken: Token<MSRP_REVIEW_AUDIT>,
        val state: MsrpReviewAuditState,
    )

    @YawnProjection
    data class BrandReadyForBrandAt(
        val brandToken: Token<BRAND>,
        val readyForBrandAt: DateTime,
    )

    @YawnProjection
    data class ReadyForBrandAudit(
        val auditToken: Token<MSRP_REVIEW_AUDIT>,
        val readyForBrandAt: DateTime,
    )
}
