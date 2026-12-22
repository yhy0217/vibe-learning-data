package com.faire.catalogs.persistence.pricing_parity.msrp_review.queries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAuditTableDef
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemEntityQueryScope
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTable
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemTableDefType
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.money.moneyOf
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.proto.data.FaireMoney
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnQueryOrder.Direction
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.NullPrecedence
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

object MsrpReviewItemQueries :
    EntityWithTokenQueries<DbMsrpReviewItem, MSRP_REVIEW_ITEM>(DbMsrpReviewItem::class.java) {

    /** Items the reviewer is currently holding in their oldest active audit. */
    fun findCurrentlyAssignedItemsForInitialReview(
        session: ReadSession,
        reviewerToken: Token<USER>,
        maxResults: Int,
        selectRequiredReviewsOnly: Boolean = false,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            add(baseInitialReviewCriterion(items, audits, selectRequiredReviewsOnly))
            addEq(items.initialReviewerToken, reviewerToken)
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
            .filterToFirstAudit(session)
    }

    /** Items available for assignment from the oldest active audit. */
    fun findUnassignedOrExpiredItemsForInitialReview(
        session: ReadSession,
        graceExpiration: DateTime,
        maxResults: Int,
        selectRequiredReviewsOnly: Boolean = false,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            add(baseInitialReviewCriterion(items, audits, selectRequiredReviewsOnly))
            add(initialReviewEligibilityCriterion(items, graceExpiration))
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
            .filterToFirstAudit(session)
    }

    /** Items available for assignment in the given audit. */
    fun findItemsByAuditForInitialReview(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        excludeReviewerToken: Token<USER>,
        excludeItemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
        graceExpiration: DateTime,
        maxResults: Int,
        selectRequiredReviewsOnly: Boolean = false,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            addEq(items.auditToken, auditToken)
            add(baseInitialReviewCriterion(items, audits, selectRequiredReviewsOnly))
            add(initialReviewEligibilityCriterion(items, graceExpiration, excludeReviewerToken = excludeReviewerToken))
            if (excludeItemTokens.isNotEmpty()) {
                addNotIn(items.token, excludeItemTokens)
            }
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
    }

    fun countAssignedItemsForInitialReviewInAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIsNotNull(items.initialReviewerToken)
        }.rowCount()
    }

    fun countTotalItemsForAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
        }.rowCount()
    }

    fun countInitialReviewsCompletedSince(
        session: ReadSession,
        reviewerToken: Token<USER>,
        reviewedAfter: DateTime,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.initialReviewerToken, reviewerToken)
            addIsNotNull(items.initialReviewCompletedAt)
            addGe(items.initialReviewCompletedAt, reviewedAfter)
        }.rowCount()
    }

    /**
     * Items in this audit whose initial review has not yet been completed. Currently escalated items
     * are excluded: they are pulled out of the normal review flow and await ops resolution rather
     * than initial review. When [selectRequiredReviewsOnly] is true, scopes to items sampled for
     * the review bypass feature ([DbMsrpReviewItem.initialReviewRequired]).
     */
    fun countItemsPendingInitialReview(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        selectRequiredReviewsOnly: Boolean = false,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIsNull(items.initialReviewCompletedAt)
            add(notCurrentlyEscalatedCriterion(items))
            if (selectRequiredReviewsOnly) {
                addEq(items.initialReviewRequired, true)
            }
        }.rowCount()
    }

    /**
     * Items in this audit that require QA review and have not yet been QA-reviewed. Currently
     * escalated items are excluded: they are pulled out of the normal review flow and await ops
     * resolution rather than QA review.
     */
    fun countItemsPendingQaReview(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addEq(items.qaReviewRequired, true)
            addIsNull(items.qaReviewCompletedAt)
            add(notCurrentlyEscalatedCriterion(items))
        }.rowCount()
    }

    /** Items in this audit that have been escalated and not yet de-escalated. */
    fun countEscalatedItems(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIsNotNull(items.escalatedAt)
            addIsNull(items.deEscalatedAt)
        }.rowCount()
    }

    /**
     * Token-only projection of items in this audit, in a stable order by ascending creation time
     * and id. When [selectRequiredReviewsOnly] is true, scopes to items sampled for the review
     * bypass feature ([DbMsrpReviewItem.initialReviewRequired]).
     */
    fun findItemTokensByAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        selectRequiredReviewsOnly: Boolean = false,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        return session.createYawnProjectedCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            if (selectRequiredReviewsOnly) {
                addEq(items.initialReviewRequired, true)
            }
            orderAsc(items.createdAt)
            orderAsc(items.id)
            project(items.token)
        }.list()
    }

    /** Tokens of items in this audit whose initial review has not yet been completed. */
    fun findItemTokensPendingInitialReview(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): List<Token<MSRP_REVIEW_ITEM>> {
        return session.createYawnProjectedCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIsNull(items.initialReviewCompletedAt)
            project(items.token)
        }.list()
    }

    fun filterItemTokensInAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        itemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
    ): Set<Token<MSRP_REVIEW_ITEM>> {
        if (itemTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addIn(items.token, itemTokens)
            project(items.token)
        }.set()
    }

    /** Items the QA reviewer is currently holding in their oldest active secondary-review audit. */
    fun findCurrentlyAssignedItemsForQaReview(
        session: ReadSession,
        reviewerToken: Token<USER>,
        maxResults: Int,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            add(baseQaReviewCriterion(items, audits))
            addEq(items.qaReviewerToken, reviewerToken)
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
            .filterToFirstAudit(session)
    }

    /** Items available for QA assignment from the oldest active secondary-review audit. */
    fun findUnassignedOrExpiredItemsForQaReview(
        session: ReadSession,
        graceExpiration: DateTime,
        maxResults: Int,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            add(baseQaReviewCriterion(items, audits))
            add(assignableQaReviewCriterion(items, graceExpiration))
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
            .filterToFirstAudit(session)
    }

    /** Items available for QA assignment in the given audit. */
    fun findItemsByAuditForQaReview(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        excludeReviewerToken: Token<USER>,
        excludeItemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
        graceExpiration: DateTime,
        maxResults: Int,
    ): List<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            val audits = join(items.audit)
            addEq(items.auditToken, auditToken)
            add(baseQaReviewCriterion(items, audits))
            add(assignableQaReviewCriterion(items, graceExpiration, excludeReviewerToken = excludeReviewerToken))
            if (excludeItemTokens.isNotEmpty()) {
                addNotIn(items.token, excludeItemTokens)
            }
            withReviewAssignmentOrder(items, audits)
        }
            .maxResults(maxResults)
            .list()
    }

    /** Items in the audit that have been assigned to a QA reviewer (qaReviewRequired AND qaReviewerToken set). */
    fun countAssignedItemsForQaReviewInAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addEq(items.qaReviewRequired, true)
            addIsNotNull(items.qaReviewerToken)
        }.rowCount()
    }

    /**
     * The count of initial-review-required items per audit for the given [auditTokens]. Audits with
     * no such items are absent from the result map, so callers should treat a missing key as zero.
     *
     * Returns an empty map when [auditTokens] is empty.
     */
    fun countInitialReviewRequiredItemsByAuditToken(
        session: ReadSession,
        auditTokens: Set<Token<MSRP_REVIEW_AUDIT>>,
    ): Map<Token<MSRP_REVIEW_AUDIT>, Long> {
        if (auditTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewItemTable) { items ->
            addIn(items.auditToken, auditTokens)
            addEq(items.initialReviewRequired, true)
            project(
                YawnProjections.pair(
                    YawnProjections.groupBy(items.auditToken),
                    YawnProjections.count(items.id),
                ),
            )
        }.list().associate { it.first to it.second }
    }

    /** Total items in the audit that require QA review. */
    fun countQaRequiredItemsForAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
            addEq(items.qaReviewRequired, true)
        }.rowCount()
    }

    /** QA reviews completed by this reviewer on or after [reviewedAfter]. */
    fun countQaReviewsCompletedSince(
        session: ReadSession,
        reviewerToken: Token<USER>,
        reviewedAfter: DateTime,
    ): Long {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.qaReviewerToken, reviewerToken)
            addIsNotNull(items.qaReviewCompletedAt)
            addGe(items.qaReviewCompletedAt, reviewedAfter)
        }.rowCount()
    }

    /**
     * Returns a page of items for the given audit, for a stable paginated read across the full item
     * set (regardless of review state). Escalated items are always placed first, since they are
     * pulled out of the normal review flow and need ops attention, and are ordered by escalation
     * time within that group; the remaining items are ordered by creation time.
     */
    fun findItemsByAuditPaginated(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbMsrpReviewItem> {
        return session.createYawnCriteria(DbMsrpReviewItemTable) { items ->
            addEq(items.auditToken, auditToken)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf(
                { YawnQueryOrder(escalatedAt, Direction.ASC, NullPrecedence.LAST) },
                { YawnQueryOrder.asc(createdAt) },
                { YawnQueryOrder.asc(id) },
            ),
            uniqueColumn = { id },
        )
    }

    /**
     * Token-only projection of every review-item product option under [auditToken], joined to its
     * parent item's final verdict fields for MSRP review output writeback. When
     * [selectRequiredReviewsOnly] is true, scopes to items sampled for the review bypass feature
     * ([DbMsrpReviewItem.initialReviewRequired]).
     */
    fun findReviewedItemOptionsWithPricesByAudit(
        session: ReadSession,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        selectRequiredReviewsOnly: Boolean = false,
    ): List<ReviewedItemOptionWithPrices> {
        return session.createYawnProjectedCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            val reviewItem = join(itemOptions.reviewItem)
            addEq(reviewItem.auditToken, auditToken)
            if (selectRequiredReviewsOnly) {
                addEq(reviewItem.initialReviewRequired, true)
            }
            project(
                MsrpReviewItemQueries_ReviewedItemOptionWithPricesProjection.create(
                    reviewItemToken = itemOptions.cid.reviewItemToken,
                    productUniversePriceToken = itemOptions.productUniversePriceToken,
                    noMatchReason = reviewItem.noMatchReason,
                    noPriceReason = reviewItem.noPriceReason,
                    observedPriceMinor = reviewItem.observedPriceMinor,
                    observedPriceCurrency = reviewItem.observedPriceCurrency,
                    observedCaseSize = reviewItem.observedCaseSize,
                    initialReviewCompletedAt = reviewItem.initialReviewCompletedAt,
                    qaReviewCompletedAt = reviewItem.qaReviewCompletedAt,
                    initialReviewBypassStatus = reviewItem.initialReviewBypassStatus,
                    brandMatchConfirmed = reviewItem.brandMatchConfirmed,
                ),
            )
        }.list()
    }

    fun fetchProductOptionsByTokens(
        session: ReadSession,
        tokens: Collection<Token<MSRP_REVIEW_ITEM>>,
    ): Map<Token<MSRP_REVIEW_ITEM>, List<DbMsrpReviewItemProductOption>> {
        if (tokens.isEmpty()) return mapOf()

        return session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { options ->
            join(options.productOption)
            addIn(options.cid.reviewItemToken, tokens)
        }.list().groupBy { it.reviewItemToken }
    }

    /** Matches items that are not currently escalated (never escalated, or already de-escalated). */
    private fun notCurrentlyEscalatedCriterion(
        items: DbMsrpReviewItemTableDefType,
    ): YawnQueryCriterion<DbMsrpReviewItem> {
        return YawnRestrictions.or(
            YawnRestrictions.isNull(items.escalatedAt),
            YawnRestrictions.isNotNull(items.deEscalatedAt),
        )
    }

    /**
     * Invariants every initial-review query shares: the item belongs to an unpaused audit that is
     * still in initial review, has not yet been initially reviewed, and is not currently escalated.
     * Escalated items are pulled out of the normal review flow and await ops resolution.
     * When [selectRequiredReviewsOnly] is true, only items with initialReviewRequired = true are included.
     */
    private fun baseInitialReviewCriterion(
        items: DbMsrpReviewItemTableDefType,
        audits: DbMsrpReviewAuditTableDef<DbMsrpReviewItem>,
        selectRequiredReviewsOnly: Boolean,
    ): YawnQueryCriterion<DbMsrpReviewItem> {
        return YawnRestrictions.and(
            listOfNotNull(
                YawnRestrictions.eq(audits.state, MsrpReviewAuditState.IN_INITIAL_REVIEW),
                YawnRestrictions.eq(audits.isPaused, false),
                YawnRestrictions.isNull(items.initialReviewCompletedAt),
                notCurrentlyEscalatedCriterion(items),
                if (selectRequiredReviewsOnly) YawnRestrictions.eq(items.initialReviewRequired, true) else null,
            ),
        )
    }

    /**
     * Selects items that can be handed to a new initial reviewer: either never assigned, or assigned
     * long enough ago to another reviewer that the assignment has expired. The not-yet-completed
     * invariant is enforced by [baseInitialReviewCriterion], so it is intentionally omitted here.
     */
    private fun initialReviewEligibilityCriterion(
        items: DbMsrpReviewItemTableDefType,
        graceExpiration: DateTime,
        excludeReviewerToken: Token<USER>? = null,
    ): YawnQueryCriterion<DbMsrpReviewItem> {
        val pastGraceConditions = listOfNotNull(
            YawnRestrictions.lt(items.initialReviewAssignedAt, graceExpiration),
            excludeReviewerToken?.let { YawnRestrictions.ne(items.initialReviewerToken, it) },
            YawnRestrictions.isNull(items.initialReviewCompletedAt),
        )
        return YawnRestrictions.or(
            YawnRestrictions.isNull(items.initialReviewerToken),
            YawnRestrictions.and(pastGraceConditions),
        )
    }

    /**
     * Invariants every QA-review query shares: the item belongs to an unpaused audit that is still in
     * secondary review, requires QA, has not yet been QA-reviewed, and is not currently escalated.
     * Escalated items are pulled out of the normal review flow and await ops resolution.
     */
    private fun baseQaReviewCriterion(
        items: DbMsrpReviewItemTableDefType,
        audits: DbMsrpReviewAuditTableDef<DbMsrpReviewItem>,
    ): YawnQueryCriterion<DbMsrpReviewItem> {
        return YawnRestrictions.and(
            YawnRestrictions.eq(audits.state, MsrpReviewAuditState.IN_SECONDARY_REVIEW),
            YawnRestrictions.eq(audits.isPaused, false),
            YawnRestrictions.eq(items.qaReviewRequired, true),
            YawnRestrictions.isNull(items.qaReviewCompletedAt),
            notCurrentlyEscalatedCriterion(items),
        )
    }

    /**
     * Selects items that can be handed to a new QA reviewer: either never assigned, or assigned long
     * enough ago to another reviewer that the assignment has expired. The not-yet-completed invariant
     * is enforced by [baseQaReviewCriterion], so it is intentionally omitted here.
     */
    private fun assignableQaReviewCriterion(
        items: DbMsrpReviewItemTableDefType,
        graceExpiration: DateTime,
        excludeReviewerToken: Token<USER>? = null,
    ): YawnQueryCriterion<DbMsrpReviewItem> {
        val pastGraceConditions = listOfNotNull(
            YawnRestrictions.lt(items.qaReviewAssignedAt, graceExpiration),
            excludeReviewerToken?.let { YawnRestrictions.ne(items.qaReviewerToken, it) },
            YawnRestrictions.isNull(items.qaReviewCompletedAt),
        )
        return YawnRestrictions.or(
            YawnRestrictions.isNull(items.qaReviewerToken),
            YawnRestrictions.and(pastGraceConditions),
        )
    }

    /**
     * Sorting by IDs acts as a stable tiebreaker in the case of audits or items being created at the same time.
     */
    private fun DbMsrpReviewItemEntityQueryScope.withReviewAssignmentOrder(
        items: DbMsrpReviewItemTableDefType,
        audits: DbMsrpReviewAuditTableDef<DbMsrpReviewItem>,
    ) {
        orderAsc(audits.createdAt)
        orderAsc(audits.id)
        orderAsc(items.createdAt)
        orderAsc(items.id)
    }

    private fun List<DbMsrpReviewItem>.filterToFirstAudit(session: ReadSession): List<DbMsrpReviewItem> {
        if (isEmpty()) return listOf()
        val firstAuditToken = first().auditToken
        return filter { it.auditToken == firstAuditToken }
    }

    @YawnProjection
    data class ReviewedItemOptionWithPrices(
        val reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        val productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val noMatchReason: MsrpReviewNoMatchReason?,
        val noPriceReason: MsrpReviewNoPriceReason?,
        val observedPriceMinor: Long?,
        val observedPriceCurrency: CurrencyUnit?,
        val observedCaseSize: Long?,
        val initialReviewCompletedAt: DateTime?,
        val qaReviewCompletedAt: DateTime?,
        val initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus?,
        val brandMatchConfirmed: Boolean? = null,
    ) {
        val observedPrice: FaireMoney?
            get() {
                val minor = observedPriceMinor ?: return null
                val currency = observedPriceCurrency ?: return null
                return moneyOf(minor, currency)
            }
    }
}
