package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting.SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val JOB_BATCH_SIZE = 100

/**
 * Finds ShipBob orders that were pushed but never got a fulfillment shipment and publishes a reconcile job for each.
 * The age floor ([SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS]) keeps legitimately in-progress orders out of the candidate
 * set; the job handler creates packages one-by-one once the order is fully shipped in ShipBob, and stops if the brand
 * order is already shipped.
 *
 * Age uses fulfillment_request.pushed_at. Candidates are loaded oldest-first with no per-run cap. Partial mid-loop
 * failures are not re-queued once any fulfillment shipment exists.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobReconcileStuckOrdersTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
) : Task {

    override fun doWork() {
        val minimumAge = Duration.standardHours(settings.get(SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS).toLong())
        val pushedBefore = clock.currentDateTime().minus(minimumAge)
        val fulfillmentRequestTokens = transactor.callReplicaReadOnly { session ->
            FulfillmentRequestQueries.findTokensStuckWithoutShipments(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                pushedBefore = pushedBefore,
            )
        }
        if (fulfillmentRequestTokens.isEmpty()) {
            return
        }

        fulfillmentRequestTokens.chunked(JOB_BATCH_SIZE).forEach { batch ->
            jobPublisher.publishInBatch(batch.map { ShipbobReconcileStuckOrderJob(it) })
        }

        logger.info(
            message = "Published ShipBob stuck-order reconcile jobs",
            metadata = mapOf("totalOrders" to fulfillmentRequestTokens.size),
        )
    }
}
