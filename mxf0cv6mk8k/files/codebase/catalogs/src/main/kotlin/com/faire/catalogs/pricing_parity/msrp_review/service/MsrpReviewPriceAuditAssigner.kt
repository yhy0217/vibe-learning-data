package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries.BrandAuditTokenAndState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries.ReviewItemProductOptionWithProductUniversePrice
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Decides what to do with each candidate price.
 *
 * Per brand, the assigner looks at the brand's single active audit — an audit currently in
 * `IN_INITIAL_REVIEW`, `IN_SECONDARY_REVIEW`, or `REVIEWS_COMPLETED`. A brand can have at most
 * one such audit at a time. The audit's lifecycle stage picks the decision rule for each price:
 *  - while the audit is still in initial review, a price can replace one on an existing review
 *    option, attach to an existing review with the same grouping, or open a new review on the
 *    same audit;
 *  - once the audit is past initial review but still accepting price re-points, only the price
 *    on an existing review option for this audit can be swapped — anything else is left
 *    unenqueued and gets invalidated;
 *  - once the audit's review work is done, every price is left unenqueued and invalidated;
 *  - when the brand has no active audit, a new one is created and every price becomes a new
 *    review under it.
 *
 * Per-brand working state — the active audit, indexes of existing reviews, and registered
 * drafts for new reviews — lives in a [MsrpReviewBrandAuditLookup] constructed for each brand.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceAuditAssigner @Inject internal constructor(
    private val productOptionRetailPriceFetcher: ProductOptionRetailPriceFetcher,
) {
    fun assignProductUniversePricesToAuditAndReview(
        session: ReadSession,
        pricesToReview: List<MsrpReviewCandidatePrice>,
    ): List<MsrpReviewPriceAssignment> {
        if (pricesToReview.isEmpty()) return listOf()

        val activeAuditLookupResult = findActiveAuditByBrand(
            session = session,
            brandTokens = pricesToReview.mapToSet { it.brandToken },
        )
        // Brands found to have more than one active audit are skipped from this tick — their
        // candidate prices stay in the fetcher's view and will be retried next tick, once an
        // admin has reconciled the conflicting audits. The remaining brands proceed normally,
        // so a single corrupt brand does not block the rest of the queue.
        val eligibleCandidatePrices = if (activeAuditLookupResult.skippedBrandTokens.isEmpty()) {
            pricesToReview
        } else {
            pricesToReview.filter { it.brandToken !in activeAuditLookupResult.skippedBrandTokens }
        }
        if (eligibleCandidatePrices.isEmpty()) return listOf()

        val activeAuditByBrand = activeAuditLookupResult.activeAuditByBrand
        val context = fetchExistingAuditReviewContext(
            session = session,
            eligibleCandidatePrices = eligibleCandidatePrices,
            activeAuditByBrand = activeAuditByBrand,
        )

        return eligibleCandidatePrices.groupBy { it.brandToken }.flatMap { (brandToken, brandPricesToReview) ->
            val lookup = MsrpReviewBrandAuditLookup(
                brandToken = brandToken,
                activeAudit = activeAuditByBrand[brandToken],
                relatedReviewOptionRows = context.relatedReviewOptionRowsByBrand[brandToken].orEmpty(),
                faireRetailPriceByOptionToken = context.faireRetailPriceByOptionToken,
            )
            brandPricesToReview.sortedBy { it.capturedAt }.map { priceToReview ->
                MsrpReviewPriceAssignment(
                    candidate = priceToReview,
                    reviewItem = assignPriceToAuditAndReview(priceToReview, lookup),
                )
            }
        }
    }

    /**
     * Loads the review-side state needed to place [eligibleCandidatePrices]: the review-option
     * rows under reviewable audits that this tick could match against or re-group, and the
     * Faire-side retail price for every option that participates in the lookups (candidate
     * options and per-review grouping representatives, plus any other options on the same
     * reviews returned by the row fetch).
     */
    private fun fetchExistingAuditReviewContext(
        session: ReadSession,
        eligibleCandidatePrices: List<MsrpReviewCandidatePrice>,
        activeAuditByBrand: Map<Token<BRAND>, BrandAuditTokenAndState>,
    ): ExistingAuditReviewContext {
        // Review options are only loaded for audits still accepting changes. Audits past that
        // stage never match an incoming price against an existing review, so loading their
        // review options would be wasted work.
        val activeReviewableAuditTokens = activeAuditByBrand.values
            .filter { audit ->
                audit.state == MsrpReviewAuditState.IN_INITIAL_REVIEW ||
                    audit.state == MsrpReviewAuditState.IN_SECONDARY_REVIEW
            }
            .mapToSet { it.auditToken }
        // For each (review, product) on an active reviewable audit, fetch a single option that
        // represents the review's price grouping. Options on the same review are expected to
        // share the same Faire-side retail price and reference MSRP, so any one option carries
        // the grouping for the rest — loading more options just to look up one grouping key per
        // review would be wasted work.
        val representativePriceOptionTokens = MsrpReviewItemProductOptionQueries
            .findRepresentativeOptionTokensPerProductReviewItem(
                session = session,
                auditTokens = activeReviewableAuditTokens,
                productTokens = eligibleCandidatePrices.mapToSet { it.productToken },
            )
        // Full rows are fetched for two option sets at once: the candidate prices' own options
        // (used to detect when a candidate re-points an option already on a review) and the
        // per-review representatives above (used to group prices into reviews with the same
        // price).
        val candidatePriceOptionTokens = eligibleCandidatePrices.mapToSet { it.productOptionToken }
        val relatedReviewOptionRowsByBrand = MsrpReviewItemProductOptionQueries
            .findWithProductUniversePriceByAuditsAndOptionTokens(
                session = session,
                auditTokens = activeReviewableAuditTokens,
                productOptionTokens = candidatePriceOptionTokens + representativePriceOptionTokens,
            ).groupBy { it.brandToken }
        val faireRetailPriceByOptionToken = productOptionRetailPriceFetcher
            .findRetailPricesInBrandShopCurrencyByOptionTokens(
                session = session,
                productOptionTokens = collectOptionTokens(eligibleCandidatePrices, relatedReviewOptionRowsByBrand),
            )
        return ExistingAuditReviewContext(
            relatedReviewOptionRowsByBrand = relatedReviewOptionRowsByBrand,
            faireRetailPriceByOptionToken = faireRetailPriceByOptionToken,
        )
    }

    /** Review-side state loaded once per assigner run and consumed per brand. */
    private data class ExistingAuditReviewContext(
        val relatedReviewOptionRowsByBrand: Map<Token<BRAND>, List<ReviewItemProductOptionWithProductUniversePrice>>,
        val faireRetailPriceByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney>,
    )

    /**
     * For each [brandToken][brandTokens] with exactly one active audit, the audit token and
     * state. Brands found to have more than one active audit are an unexpected DB state — those
     * are logged loudly and surfaced separately in [FindActiveAuditByBrandResult.skippedBrandTokens]
     * so the caller can drop their candidate prices from the run and let the rest of the brands
     * finish. The brand will be retried on the next tick.
     */
    private fun findActiveAuditByBrand(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): FindActiveAuditByBrandResult {
        val auditsByBrand = MsrpReviewAuditQueries.findAuditTokensByBrandsAndStates(
            session = session,
            brandTokens = brandTokens,
            states = MsrpReviewAuditState.ACTIVE_STATES,
        )
        val activeAuditByBrand = mutableMapOf<Token<BRAND>, BrandAuditTokenAndState>()
        val skippedBrandTokens = mutableSetOf<Token<BRAND>>()
        for ((brandToken, rows) in auditsByBrand) {
            if (rows.size == 1) {
                activeAuditByBrand[brandToken] = rows.single()
            } else {
                skippedBrandTokens += brandToken
                logger.error(
                    "msrp_review_brand_has_multiple_active_audits",
                    mapOf(
                        "brandToken" to brandToken,
                        "activeAuditTokens" to rows.map { it.auditToken },
                        "activeAuditStates" to rows.map { it.state },
                    ),
                )
            }
        }
        return FindActiveAuditByBrandResult(
            activeAuditByBrand = activeAuditByBrand,
            skippedBrandTokens = skippedBrandTokens,
        )
    }

    /**
     * The active-audit lookup result, including any brands that were skipped because they had
     * more than one active audit at lookup time.
     */
    private data class FindActiveAuditByBrandResult(
        val activeAuditByBrand: Map<Token<BRAND>, BrandAuditTokenAndState>,
        val skippedBrandTokens: Set<Token<BRAND>>,
    )

    private fun assignPriceToAuditAndReview(
        priceToReview: MsrpReviewCandidatePrice,
        lookup: MsrpReviewBrandAuditLookup,
    ): ReviewItemAssignment {
        return when (lookup.activeAudit?.state) {
            MsrpReviewAuditState.IN_INITIAL_REVIEW -> assignPriceToReviewInInitialReviewAudit(priceToReview, lookup)
            MsrpReviewAuditState.IN_SECONDARY_REVIEW -> assignPriceToReviewInSecondaryReviewAudit(priceToReview, lookup)
            MsrpReviewAuditState.REVIEWS_COMPLETED -> {
                // Audit's review work is done and nothing can be added or changed. With this
                // audit still active for the brand, no new audit can be created either, so the
                // candidate price has nowhere to go.
                ReviewItemAssignment.None
            }
            null -> {
                // No active audit exists: start one for the brand and add this price as a new
                // review under it.
                val draft = lookup.getOrRegisterDraftNewReview(priceToReview)
                ReviewItemAssignment.NewReviewInNewAudit(
                    brandToken = draft.brandToken,
                    productOptionGroupingKey = draft.priceGroupingKey,
                )
            }
            MsrpReviewAuditState.READY_FOR_BRAND -> error(
                "active audit lookup never returns READY_FOR_BRAND",
            )
        }
    }

    /**
     * Audit still in initial review: the price can replace one on an existing review option,
     * attach to an existing review with the same grouping, or open a new review on this audit.
     */
    private fun assignPriceToReviewInInitialReviewAudit(
        priceToReview: MsrpReviewCandidatePrice,
        lookup: MsrpReviewBrandAuditLookup,
    ): ReviewItemAssignment {
        val reviewForOption = lookup.findReviewByPriceOptionToken(priceToReview)
        if (reviewForOption != null) {
            lookup.onReviewPriceReplaced(reviewForOption, priceToReview)
            return ReviewItemAssignment.ReplacePriceInExistingReviewOption(reviewForOption.token)
        }
        val reviewForGrouping = lookup.findReviewMatchingPrice(priceToReview)
        if (reviewForGrouping != null) {
            return ReviewItemAssignment.AttachPriceAsNewOptionToExistingReview(reviewForGrouping.token)
        }
        val draft = lookup.getOrRegisterDraftNewReview(priceToReview)
        return ReviewItemAssignment.NewReviewInExistingAudit(
            auditToken = checkNotNull(draft.auditToken),
            productOptionGroupingKey = draft.priceGroupingKey,
        )
    }

    /**
     * Audit is past initial review: the price on an existing review option for this audit can
     * still be swapped for the candidate's, but adding a new option or opening a new review
     * would invalidate the already-completed initial review.
     */
    private fun assignPriceToReviewInSecondaryReviewAudit(
        priceToReview: MsrpReviewCandidatePrice,
        lookup: MsrpReviewBrandAuditLookup,
    ): ReviewItemAssignment {
        val reviewForOption = lookup.findReviewByPriceOptionToken(priceToReview)
        return if (reviewForOption != null) {
            ReviewItemAssignment.ReplacePriceInExistingReviewOption(reviewForOption.token)
        } else {
            ReviewItemAssignment.None
        }
    }

    /**
     * Every option token referenced by this tick: directly via a price to review, or indirectly
     * via a review option already in the active audit. Both sets feed the Faire retail-price
     * lookup so existing reviews can be re-grouped against the latest Faire prices.
     */
    private fun collectOptionTokens(
        pricesToReview: List<MsrpReviewCandidatePrice>,
        reviewOptionsByBrand: Map<Token<BRAND>, List<ReviewItemProductOptionWithProductUniversePrice>>,
    ): Set<Token<PRODUCT_OPTION>> = buildSet {
        for (price in pricesToReview) {
            add(price.productOptionToken)
        }
        for ((_, rows) in reviewOptionsByBrand) {
            for (row in rows) {
                add(row.productOptionToken)
            }
        }
    }
}
