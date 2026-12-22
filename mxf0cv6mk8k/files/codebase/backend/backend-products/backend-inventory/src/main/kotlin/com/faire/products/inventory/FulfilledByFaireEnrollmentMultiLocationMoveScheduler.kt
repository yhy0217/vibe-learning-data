// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.brands.BrandFbfStatusChangedEvent
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.products.inventory.FulfilledByFaireMultiLocationMoveEnqueuedMetric.TriggeredBy
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Gives a setting override written when a brand enters Fulfilled by Faire time to propagate before the job
 * reads [ENABLE_FBF_MULTI_LOCATION_261026].
 */
private val FIRST_RUN_DELAY: Duration = Duration.ofMinutes(5)

/**
 * Moves a brand that pre-enrolls or enrolls in Fulfilled by Faire onto multi-location inventory, so the backfill only
 * has to cover brands that were already in the program when [ENABLE_FBF_MULTI_LOCATION_261026] turned on for them. The
 * job checks the setting when it runs, so a brand with it off is skipped there.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireEnrollmentMultiLocationMoveScheduler @Inject constructor(
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<BrandFbfStatusChangedEvent> {
    override fun consumeBatch(events: List<BrandFbfStatusChangedEvent>) {
        val enqueuedEvents = events
            .filter { FaireFulfillmentEligibilityChecker.isFbfEnrolledOrPreEnrolledStatusType(it.newStatus) }
            .distinctBy { it.brandToken }
        if (enqueuedEvents.isEmpty()) {
            return
        }
        jobPublisher.publishBatch(
            enqueuedEvents.map { event ->
                JobWithDelay(
                    job = MoveFulfilledByFaireBrandToMultiLocationJob(brandToken = event.brandToken, dryRun = false),
                    delay = FIRST_RUN_DELAY,
                )
            },
        )
        for (event in enqueuedEvents) {
            FulfilledByFaireMultiLocationMoveEnqueuedMetric.increment(triggeredBy(event.newStatus), dryRun = false)
        }
    }

    private fun triggeredBy(newStatus: FulfilledByFaireStatusType): TriggeredBy =
        if (newStatus == FulfilledByFaireStatusType.PRE_ENROLLED) {
            TriggeredBy.STATUS_CHANGED_TO_PRE_ENROLLED
        } else {
            TriggeredBy.STATUS_CHANGED_TO_ENROLLED
        }
}
