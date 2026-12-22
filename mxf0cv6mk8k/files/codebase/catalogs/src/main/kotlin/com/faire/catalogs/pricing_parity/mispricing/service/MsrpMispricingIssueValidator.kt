package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_DOWNRANKED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_NEWER_PRICE_AVAILABLE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validation for [MsrpMispricingIssue] mutations and the home for the status sets those rules share.
 * [validateOnCreate] never throws — every rejected create comes back as a
 * [MispricingIssueCreateSkipReason] for the caller to log and skip on.
 */
@Singleton
internal class MsrpMispricingIssueValidator @Inject constructor(
    private val resolutionHelper: ProductUniverseProductOptionPriceResolutionHelper,
    private val temporaryWSPCoolDownChecker: TemporaryWSPCoolDownChecker,
    private val cooldownGate: MsrpIssueCooldownGate,
) {
    companion object {
        /** Statuses a freshly created issue, or an open detection being refreshed, is allowed to be in. */
        val CREATION_STATUSES = setOf(PENDING, REVIEW_REQUIRED)

        /** Review statuses that record the resolved outcome of an initial or QA review. */
        val REVIEW_OUTCOME_STATUSES = setOf(
            INITIAL_REVIEW_AUTO_VERIFIED,
            INITIAL_REVIEW_AUTO_REJECTED,
            INITIAL_REVIEW_MANUALLY_VERIFIED,
            INITIAL_REVIEW_MANUALLY_REJECTED,
            QA_REVIEW_MANUALLY_VERIFIED,
            QA_REVIEW_MANUALLY_REJECTED,
        )

        /** Review statuses that record a price being skipped out of the review pipeline. */
        val SKIP_REVIEW_STATUSES = setOf(
            SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
            SKIPPED_AUDIT_IN_PROGRESS,
            SKIPPED_POST_REVIEW_COOL_OFF,
            SKIPPED_NEWER_PRICE_AVAILABLE,
            SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT,
            SKIPPED_BRAND_DOWNRANKED,
        )
    }

    /** Validates [issue] before it is persisted, returning the first [MispricingIssueCreateSkipReason] found. */
    fun validateOnCreate(
        session: ReadSession,
        issue: MsrpMispricingIssue,
        skipCooldownCheck: Boolean = false,
    ): MispricingIssueCreateSkipReason? {
        val issues = listOf(issue)
        val cooldownEnforcement = if (skipCooldownCheck) {
            MsrpIssueCooldownGate.Enforcement.NONE
        } else {
            cooldownGate.enforcementFor(issues)
        }
        return validateBatchOnCreate(session, issues, cooldownEnforcement).single()
    }

    /**
     * Validates [issues] in order, returning one skip reason (or `null` to create) per issue. Existing
     * rows and retail prices are loaded up front in bulk, and each issue that passes counts as an
     * existing row for the issues after it, so the result matches creating them one at a time.
     */
    fun validateBatchOnCreate(
        session: ReadSession,
        issues: List<MsrpMispricingIssue>,
        cooldownEnforcement: MsrpIssueCooldownGate.Enforcement,
    ): List<MispricingIssueCreateSkipReason?> {
        val existingIssueKeys = ProductUniverseProductOptionPriceQueries.findExistingProductOptionAndCanonicalCrawlTokens(
            session = session,
            productOptionAndCanonicalCrawlTokens = issues.mapNotNull { it.issueKey },
        ).toMutableSet()
        val retailPricesByOptionToken = ProductOptionPriceQueries.findActiveRetailPricesByOptionTokens(
            session = session,
            productOptionTokens = issues.mapToSet { it.productOptionToken },
        )

        return issues.map { issue ->
            val skipReason = validateStatus(issue)
                ?: validateIssueType(issue)
                ?: validateSource(issue)
                ?: validateCoolDown(issue)
                ?: cooldownEnforcement.validate(issue)
                ?: validateDuplicate(issue, existingIssueKeys)
                ?: validatePrice(issue, retailPricesByOptionToken)
            val issueKey = issue.issueKey
            if (skipReason == null && issueKey != null) existingIssueKeys.add(issueKey)
            skipReason
        }
    }

    /** Rejects a review status that is incoherent with the issue's current [currentStatus]. */
    fun validateReviewStatusCoherence(
        currentStatus: ProductUniverseProductOptionPriceStatus,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus,
    ) {
        check(currentStatus != RESOLVED) {
            "Cannot set review status $reviewStatus on a $RESOLVED mispricing issue"
        }
        if (reviewStatus in SKIP_REVIEW_STATUSES) {
            check(currentStatus in CREATION_STATUSES) {
                "Cannot set skip-review status $reviewStatus on a mispricing issue in status $currentStatus"
            }
        }
    }

    private fun validateStatus(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? {
        if (issue.status !in CREATION_STATUSES) {
            return MispricingIssueCreateSkipReason.InvalidInitialStatus(issue.status)
        }
        return null
    }

    private fun validateIssueType(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? {
        return when (issue.issueType) {
            OVERPRICED, UNDERPRICED ->
                if (issue.referenceMsrpCents <= 0) {
                    MispricingIssueCreateSkipReason.NonPositiveReferenceMsrp
                } else {
                    null
                }
        }
    }

    private fun validateSource(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? {
        return when (issue.source) {
            BRAND_WEBSITE ->
                if (issue.canonicalCrawlToken == null) {
                    MispricingIssueCreateSkipReason.MissingCanonicalCrawlToken
                } else {
                    null
                }
            SHOPIFY_INTEGRATION, AMAZON -> null
        }
    }

    private fun validateCoolDown(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? =
        if (temporaryWSPCoolDownChecker.isInCoolDown(issue.brandToken)) {
            MispricingIssueCreateSkipReason.BrandInWspCoolDown
        } else {
            null
        }

    private fun validateDuplicate(
        issue: MsrpMispricingIssue,
        existingIssueKeys: Set<Pair<Token<PRODUCT_OPTION>, String>>,
    ): MispricingIssueCreateSkipReason? {
        val issueKey = issue.issueKey ?: return null
        return if (issueKey in existingIssueKeys) MispricingIssueCreateSkipReason.DuplicateIssue else null
    }

    private fun validatePrice(
        issue: MsrpMispricingIssue,
        retailPricesByOptionToken: Map<Token<PRODUCT_OPTION>, List<ProductOptionPriceQueries.OptionRetailPrice>>,
    ): MispricingIssueCreateSkipReason? {
        val currentRetailPriceCents = retailPricesByOptionToken[issue.productOptionToken]
            ?.firstOrNull { price -> price.currency?.code == issue.currency }
            ?.retailPriceCents
            ?: return MispricingIssueCreateSkipReason.NoCurrentRetailPrice
        if (resolutionHelper.isResolved(currentRetailPriceCents, issue.referenceMsrpCents, issue.issueType)) {
            return MispricingIssueCreateSkipReason.PriceNotAViolation(currentRetailPriceCents)
        }
        return null
    }
}

/** Why [MsrpMispricingIssueValidator.validateOnCreate] decided a mispricing issue should not be created. */
internal sealed interface MispricingIssueCreateSkipReason {
    /** The initial status is not one of [MsrpMispricingIssueValidator.CREATION_STATUSES]. */
    data class InvalidInitialStatus(val status: ProductUniverseProductOptionPriceStatus) :
        MispricingIssueCreateSkipReason

    /** The reference MSRP must be positive for the issue to be meaningful. */
    data object NonPositiveReferenceMsrp : MispricingIssueCreateSkipReason

    /** A BRAND_WEBSITE issue requires a canonical crawl token identifying the crawl that detected it. */
    data object MissingCanonicalCrawlToken : MispricingIssueCreateSkipReason

    /** The brand is inside a WSP cool-down window, so a new MSRP issue must not be created. */
    data object BrandInWspCoolDown : MispricingIssueCreateSkipReason

    /** The brand has an unexpired cooldown or exemption for [programs], each a program the issue belongs to. */
    data class BrandProgramBlocked(val programs: Set<PricingProgram>) : MispricingIssueCreateSkipReason

    /** A row for the same product option and canonical crawl token already exists. */
    data object DuplicateIssue : MispricingIssueCreateSkipReason

    /** The product option has no current retail price in the issue currency to verify against. */
    data object NoCurrentRetailPrice : MispricingIssueCreateSkipReason

    /** The current retail price already conforms to the reference MSRP, so there is nothing to flag. */
    data class PriceNotAViolation(val currentRetailPriceCents: Long) : MispricingIssueCreateSkipReason
}
