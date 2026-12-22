package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.jobs.ResolveProductUniverseProductOptionPricesJob
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.MsrpReopenEligibilityResolver
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RESOLVE_REASON = "retail_price_conforms_to_reference_msrp"
private const val REOPEN_REASON = "retail_price_no_longer_conforms_to_reference_msrp"

private val OPEN_ISSUE_STATUSES = setOf(
    ProductUniverseProductOptionPriceStatus.PENDING,
    ProductUniverseProductOptionPriceStatus.REJECTED,
    ProductUniverseProductOptionPriceStatus.APPEALED,
    ProductUniverseProductOptionPriceStatus.STALE,
)

@TagProductArea(ProductArea.PRICING_PARITY)
@Singleton
internal class ResolveProductUniverseProductOptionPricesJobHandler @Inject constructor(
    private val clock: Clock,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val egregiousPricingAlertBannerEventPublisher: EgregiousPricingAlertBannerEventPublisher,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val resolutionHelper: ProductUniverseProductOptionPriceResolutionHelper,
    private val transactor: Transactor,
) : JobHandler<ResolveProductUniverseProductOptionPricesJob> {

    override fun handle(job: ResolveProductUniverseProductOptionPricesJob): JobRun {
        val now = clock.currentDateTime()

        transactor.callPrimary { session ->
            var resolvedEgregiousPendingIssue = false
            var reopenedEgregiousPendingIssue = false
            val issueDeadlines by lazy { deadlineResolver.issueDeadlinesFor(session, job.brandToken) }
            val dbOpenPricingIssues = ProductUniverseProductOptionPriceQueries.findByProductOptionTokenAndStatuses(
                session = session,
                productOptionToken = job.productOptionToken,
                statuses = OPEN_ISSUE_STATUSES,
            )
            val dbResolvedPricingIssues = ProductUniverseProductOptionPriceQueries.findStampedEgregiousResolvedByProductOptionToken(
                session = session,
                productOptionToken = job.productOptionToken,
            )
            val dbPricingIssues = dbOpenPricingIssues + dbResolvedPricingIssues
            if (dbPricingIssues.isEmpty()) return@callPrimary

            val productOptionPriceId = job.productOptionPriceId
            val currentRetailPriceCents: Long
            val currentCurrencyCode: String
            if (productOptionPriceId == null) {
                currentRetailPriceCents = job.retailPriceCents ?: return@callPrimary
                currentCurrencyCode = job.currencyCode ?: return@callPrimary
            } else {
                // Fetch the latest retail price in case it was updated since the job was run
                val dbProductOptionPrice =
                    ProductOptionPriceQueries.findByIdOrNull(session, productOptionPriceId) ?: return@callPrimary
                if (dbProductOptionPrice.deleted) return@callPrimary

                currentRetailPriceCents = dbProductOptionPrice.retailPriceCents ?: return@callPrimary
                currentCurrencyCode = dbProductOptionPrice.currency?.code ?: return@callPrimary
            }

            for (dbPricingIssue in dbPricingIssues) {
                val referenceMsrpCents = dbPricingIssue.referenceMsrp.amountCents ?: continue
                if (dbPricingIssue.referenceMsrp.currency != currentCurrencyCode) continue
                if (resolutionHelper.isResolved(currentRetailPriceCents, referenceMsrpCents, dbPricingIssue.issueType)) {
                    if (dbPricingIssue.status == ProductUniverseProductOptionPriceStatus.RESOLVED) continue
                    if (
                        dbPricingIssue.isEgregious == true &&
                        dbPricingIssue.status == ProductUniverseProductOptionPriceStatus.PENDING
                    ) {
                        resolvedEgregiousPendingIssue = true
                    }
                    msrpMispricingIssueService.resolve(dbPricingIssue.token, RESOLVE_REASON, session)
                } else if (
                    MsrpReopenEligibilityResolver.isEligibleForReopen(
                        status = dbPricingIssue.status,
                        isEgregious = dbPricingIssue.isEgregious,
                        deadline = issueDeadlines.deadlineOf(dbPricingIssue.readyForActionsAt),
                        now = now,
                    )
                ) {
                    msrpMispricingIssueService.reopenToPending(dbPricingIssue.token, REOPEN_REASON, session)
                    reopenedEgregiousPendingIssue = true
                }
            }

            if (reopenedEgregiousPendingIssue) {
                session.addPostCommitTask {
                    egregiousPricingAlertBannerEventPublisher.maybePublishShow(job.brandToken)
                }
            }
            if (resolvedEgregiousPendingIssue) {
                session.addPostCommitTask {
                    egregiousPricingAlertBannerEventPublisher.maybePublishHideIfNoActiveEgregiousAlert(job.brandToken)
                }
            }
        }

        return JobRun.done()
    }
}
