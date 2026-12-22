package com.faire.catalogs.persistence.pricing_parity.feedback.queries
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssueTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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

/** Queries for [DbCatalogMispricingResolutionFeedbackIssue] rows. */
@TagProductArea(ProductArea.PRICING_PARITY)
object MispricingResolutionFeedbackIssueQueries {

    @YawnProjection
    internal data class FeedbackTokenCount(
        val feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        val count: Long,
    )

    @YawnProjection
    internal data class FeedbackTokenSource(
        val feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        val source: ProductUniverseProductOptionPriceSource,
    )

    /**
     * For each feedback token in [feedbackTokens], counts how many linked issues have a
     * product-universe price in one of [priceStatuses]. When [isSelectedForReviewOnly] is true,
     * only issues marked selected for agent review are counted. Feedback tokens with no matching
     * rows are absent from the result map.
     */
    fun countPriceStatusesByFeedbackTokens(
        session: ReadSession,
        feedbackTokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
        priceStatuses: Set<ProductUniverseProductOptionPriceStatus>,
        isSelectedForReviewOnly: Boolean,
    ): Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long> {
        if (feedbackTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addIn(issues.cid.mispricingResolutionFeedbackToken, feedbackTokens)
            if (isSelectedForReviewOnly) {
                addEq(issues.isSelectedForReview, true)
            }
            val prices = join(issues.productUniversePrice)
            addIn(prices.status, priceStatuses)
            project(
                MispricingResolutionFeedbackIssueQueries_FeedbackTokenCountProjection.create(
                    feedbackToken = YawnProjections.groupBy(issues.cid.mispricingResolutionFeedbackToken),
                    count = YawnProjections.count(issues.cid.productUniverseProductOptionPriceToken),
                ),
            )
        }.list().associate { it.feedbackToken to it.count }
    }

    /**
     * For each feedback token in [feedbackTokens], returns the distinct sources of its linked
     * egregious product-universe prices. Only egregious rows are considered because enforcement
     * (outreach, banners, appeal decision emails) is driven solely by egregious issues; non-egregious
     * rows must not influence source-based gating. Feedback tokens with no matching rows are absent.
     */
    fun findEgregiousPriceSourcesByFeedbackTokens(
        session: ReadSession,
        feedbackTokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
    ): Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Set<ProductUniverseProductOptionPriceSource>> {
        if (feedbackTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addIn(issues.cid.mispricingResolutionFeedbackToken, feedbackTokens)
            val prices = join(issues.productUniversePrice)
            addEq(prices.isEgregious, true)
            project(
                MispricingResolutionFeedbackIssueQueries_FeedbackTokenSourceProjection.create(
                    feedbackToken = YawnProjections.groupBy(issues.cid.mispricingResolutionFeedbackToken),
                    source = YawnProjections.groupBy(prices.source),
                ),
            )
        }.list()
            .groupBy { it.feedbackToken }
            .mapValues { (_, rows) -> rows.mapToSet { it.source } }
    }

    /**
     * Returns the product-option-price tokens linked to each feedback token in [feedbackTokens].
     * Feedback tokens with no matching rows are absent from the result map.
     */
    fun findPriceTokensByFeedbackTokens(
        session: ReadSession,
        feedbackTokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
    ): Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>> {
        if (feedbackTokens.isEmpty()) return mapOf()
        return session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addIn(issues.cid.mispricingResolutionFeedbackToken, feedbackTokens)
        }.list()
            .groupBy { it.mispricingResolutionFeedbackToken }
            .mapValues { (_, rows) -> rows.map { it.productUniverseProductOptionPriceToken } }
    }

    /**
     * For each feedback token in [feedbackTokens], counts all of its linked issues, whatever their
     * price status or review selection. Feedback tokens with no issues are absent from the result map.
     */
    fun countByFeedbackTokens(
        session: ReadSession,
        feedbackTokens: Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>,
    ): Map<Token<MISPRICING_RESOLUTION_FEEDBACK>, Long> {
        if (feedbackTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addIn(issues.cid.mispricingResolutionFeedbackToken, feedbackTokens)
            project(
                MispricingResolutionFeedbackIssueQueries_FeedbackTokenCountProjection.create(
                    feedbackToken = YawnProjections.groupBy(issues.cid.mispricingResolutionFeedbackToken),
                    count = YawnProjections.count(issues.cid.productUniverseProductOptionPriceToken),
                ),
            )
        }.list().associate { it.feedbackToken to it.count }
    }

    /**
     * Returns the product-option-price tokens under [feedbackToken] that are selected for agent
     * review and whose price is in one of [priceStatuses] — the options an agent is assigned to
     * decide on an appeal.
     */
    fun findSelectedForReviewPriceTokensByFeedbackToken(
        session: ReadSession,
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        priceStatuses: Set<ProductUniverseProductOptionPriceStatus>,
    ): Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return session.createYawnProjectedCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addEq(issues.cid.mispricingResolutionFeedbackToken, feedbackToken)
            addEq(issues.isSelectedForReview, true)
            val prices = join(issues.productUniversePrice)
            addIn(prices.status, priceStatuses)
            project(issues.cid.productUniverseProductOptionPriceToken)
        }.set()
    }

    /**
     * Returns the feedback tokens linked to each price token in [priceTokens] (the inverse of
     * [findPriceTokensByFeedbackTokens]). Used to reach the appeal covering an appeal-state price
     * row. Price tokens with no linked feedback are absent from the result map.
     */
    fun findFeedbackTokensByPriceTokens(
        session: ReadSession,
        priceTokens: Collection<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    ): Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, Set<Token<MISPRICING_RESOLUTION_FEEDBACK>>> {
        if (priceTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addIn(issues.cid.productUniverseProductOptionPriceToken, priceTokens.toSet())
            project(
                YawnProjections.pair(
                    issues.cid.productUniverseProductOptionPriceToken,
                    issues.cid.mispricingResolutionFeedbackToken,
                ),
            )
        }.list()
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, feedbackTokens) -> feedbackTokens.toSet() }
    }

    /**
     * Powers the per-product-option issues list an agent steps through when reviewing a brand's
     * MSRP appeal. Only a sampled subset of a feedback's flagged prices is selected for manual
     * review, so this returns that subset for [feedbackToken] and only selects relevant
     * ([priceStatuses]) for review to be displayed. Results are paginated with a stable order so the
     * agent can page through them without rows shifting or repeating.
     */
    fun findSelectedForReviewByFeedbackTokenPaginated(
        session: ReadSession,
        feedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        priceStatuses: Set<ProductUniverseProductOptionPriceStatus>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbCatalogMispricingResolutionFeedbackIssue> {
        return session.createYawnCriteria(DbCatalogMispricingResolutionFeedbackIssueTable) { issues ->
            addEq(issues.cid.mispricingResolutionFeedbackToken, feedbackToken)
            addEq(issues.isSelectedForReview, true)
            val prices = join(issues.productUniversePrice)
            addIn(prices.status, priceStatuses)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf(
                { YawnQueryOrder.asc(createdAt) },
                { YawnQueryOrder.asc(cid.productUniverseProductOptionPriceToken) },
            ),
            uniqueColumn = { cid.productUniverseProductOptionPriceToken },
        )
    }
}
