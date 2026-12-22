package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.catalogs.pricing_parity.mispricing.jobs.RejectProductUniverseProductOptionPricesJob
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val REJECT_REASON = "brand_rejected_pricing_issue"

private const val APPEAL_REASON = "egregious_rejection_requires_appeal_review"

@TagProductArea(ProductArea.PRICING_PARITY)
@Singleton
internal class RejectProductUniverseProductOptionPricesJobHandler @Inject constructor(
    private val egregiousPricingAlertBannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
    private val feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val settings: Settings,
    private val transactor: Transactor,
) : JobHandler<RejectProductUniverseProductOptionPricesJob> {

    override fun handle(job: RejectProductUniverseProductOptionPricesJob): JobRun {
        val egregiousPricingEnforcementEnabled =
            settings.get(job.brandToken, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525)
        transactor.callPrimary { session ->
            var transitionedEgregiousIssueOutOfPending = false
            val dbProductUniverseProductOptionPrices =
                ProductUniverseProductOptionPriceQueries.findPendingByBrandAndTokens(
                    session = session,
                    brandToken = job.brandToken,
                    productUniverseProductOptionPriceTokens = job.productUniverseProductOptionPriceTokens,
                )
            for (dbProductUniverseProductOptionPrice in dbProductUniverseProductOptionPrices) {
                if (
                    egregiousPricingEnforcementEnabled &&
                    dbProductUniverseProductOptionPrice.isEgregious == true
                ) {
                    transitionedEgregiousIssueOutOfPending = true
                    msrpMispricingIssueService.appeal(dbProductUniverseProductOptionPrice.token, APPEAL_REASON, session)
                } else {
                    msrpMispricingIssueService.reject(dbProductUniverseProductOptionPrice.token, REJECT_REASON, session)
                }
            }

            linkFeedbackToProcessedIssues(session, job, dbProductUniverseProductOptionPrices)

            if (transitionedEgregiousIssueOutOfPending) {
                session.addPostCommitTask {
                    egregiousPricingAlertBannerEventPublisher.maybePublishHideIfNoActiveEgregiousAlert(job.brandToken)
                }
            }
        }
        return JobRun.done()
    }

    /**
     * Links every issue processed in this chunk to the single feedback row created up front by the reject service.
     * The feedback token is only populated when egregious pricing enforcement was enabled and feedback was provided,
     * so when the setting is off there is nothing to link.
     */
    private fun linkFeedbackToProcessedIssues(
        session: WriteSession,
        job: RejectProductUniverseProductOptionPricesJob,
        dbProductUniverseProductOptionPrices: List<DbCatalogProductUniverseProductOptionPrice>,
    ) {
        val feedbackToken = job.mispricingResolutionFeedbackToken ?: return

        for (dbProductUniverseProductOptionPrice in dbProductUniverseProductOptionPrices) {
            val isSelectedForReview =
                job.selectedForReviewTokens?.contains(dbProductUniverseProductOptionPrice.token) == true
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedbackToken,
                productUniverseProductOptionPriceToken = dbProductUniverseProductOptionPrice.token,
                productUrl = job.feedbackProductUrlByToken?.get(dbProductUniverseProductOptionPrice.token),
                isSelectedForReview = isSelectedForReview,
            )
        }
    }
}
