package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewEnqueueJob
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditSetupService
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidateBatch
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidatePriceFetcher
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceAssignmentWriter
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceAuditAssigner
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceBrandEligibilityChecker
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceInvalidator
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Handler for [MsrpReviewEnqueueJob]: performs one MSRP enqueue tick end-to-end.
 *
 *  1. Read [MsrpReviewCandidateBatch] via [MsrpReviewCandidatePriceFetcher] on the primary and
 *     bulk-invalidate the fetcher's stale price tokens immediately on the primary
 *     (`SKIPPED_NEWER_PRICE_AVAILABLE`).
 *  2. Run [MsrpReviewPriceBrandEligibilityChecker] over the latest prices to drop brands that are
 *     not in MSRP enforcement (`SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT`), downranked
 *     (`SKIPPED_BRAND_DOWNRANKED`) or in the post-audit cool-off window
 *     (`SKIPPED_POST_REVIEW_COOL_OFF`), invalidating those prices. If the brands service can't be
 *     reached for the downrank check, the job fails before queuing anything and is retried.
 *  3. If any eligible prices remain, open a single primary write transaction:
 *     [MsrpReviewPriceAuditAssigner] computes the per-price audit/review assignments
 *     (read-only) and [MsrpReviewPriceAssignmentWriter] creates the audits/items/option-rows
 *     and applies any Case-A price replacements with bulk price invalidation.
 *  4. After the assignment write, hand the affected brands to [MsrpAuditSetupService] which marks
 *     items for initial review on any audit whose reviews are now fully created: a fixed subset
 *     the first time the audit is sampled, or every item in the audit thereafter.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewEnqueueJobHandler @Inject internal constructor(
    private val msrpReviewCandidatePriceFetcher: MsrpReviewCandidatePriceFetcher,
    private val msrpReviewPriceInvalidator: MsrpReviewPriceInvalidator,
    private val msrpReviewPriceBrandEligibilityChecker: MsrpReviewPriceBrandEligibilityChecker,
    private val msrpReviewPriceAuditAssigner: MsrpReviewPriceAuditAssigner,
    private val msrpReviewPriceAssignmentWriter: MsrpReviewPriceAssignmentWriter,
    private val transactor: Transactor,
    private val msrpAuditSetupService: MsrpAuditSetupService,
) : JobHandler<MsrpReviewEnqueueJob> {
    override fun handle(job: MsrpReviewEnqueueJob): JobRun {
        val candidatePriceBatch = transactor.callPrimaryReadOnly { session ->
            msrpReviewCandidatePriceFetcher.fetchCandidatePrices(session)
        }
        if (candidatePriceBatch.stalePriceTokens.isNotEmpty()) {
            transactor.callPrimary { session ->
                msrpReviewPriceInvalidator.markPricesInvalid(
                    session = session,
                    priceTokens = candidatePriceBatch.stalePriceTokens,
                    reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_NEWER_PRICE_AVAILABLE,
                )
            }
        }

        val eligibilityResult = msrpReviewPriceBrandEligibilityChecker
            .partitionPricesByBrandEligibility(candidatePriceBatch.latestPrices)
        if (eligibilityResult.notInMsrpEnforcementPriceTokens.isNotEmpty() ||
            eligibilityResult.downrankedPriceTokens.isNotEmpty() ||
            eligibilityResult.coolOffPriceTokens.isNotEmpty()
        ) {
            transactor.callPrimary { session ->
                msrpReviewPriceInvalidator.markPricesInvalid(
                    session = session,
                    priceTokens = eligibilityResult.notInMsrpEnforcementPriceTokens,
                    reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT,
                )
                msrpReviewPriceInvalidator.markPricesInvalid(
                    session = session,
                    priceTokens = eligibilityResult.downrankedPriceTokens,
                    reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_DOWNRANKED,
                )
                msrpReviewPriceInvalidator.markPricesInvalid(
                    session = session,
                    priceTokens = eligibilityResult.coolOffPriceTokens,
                    reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF,
                )
            }
        }

        val eligiblePrices = eligibilityResult.eligiblePrices
        if (eligiblePrices.isNotEmpty()) {
            transactor.callPrimary { session ->
                val assignments = msrpReviewPriceAuditAssigner.assignProductUniversePricesToAuditAndReview(
                    session = session,
                    pricesToReview = eligiblePrices,
                )
                msrpReviewPriceAssignmentWriter.addPriceAssignmentsToReviewQueue(
                    session = session,
                    assignments = assignments,
                )
            }
        }

        val auditsSampled = msrpAuditSetupService
            .performInitialReviewSelectionMarking(eligiblePrices.mapToSet { it.brandToken }.toList())

        logger.info(
            "msrp_enqueue_tick_completed",
            mapOf(
                "optionsProcessed" to eligiblePrices.size,
                "productsProcessed" to eligiblePrices.mapToSet { it.productToken }.size,
                "skippedNotInMsrpEnforcementCount" to eligibilityResult.notInMsrpEnforcementPriceTokens.size,
                "skippedDownrankedCount" to eligibilityResult.downrankedPriceTokens.size,
                "skippedCoolOffCount" to eligibilityResult.coolOffPriceTokens.size,
                "auditsSampled" to auditsSampled,
            ),
        )
        return JobRun.done()
    }
}
