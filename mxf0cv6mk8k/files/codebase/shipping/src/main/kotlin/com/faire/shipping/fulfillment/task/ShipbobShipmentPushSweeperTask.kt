package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_SHIPMENT_PUSH_261112
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.BacklogKind
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val PAGE_SIZE = 1_000
private const val JOB_BATCH_SIZE = 100

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPushSweeperTask @Inject internal constructor(
    private val shipbobShipmentPushStore: ShipbobShipmentPushStore,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val clock: Clock,
) : Task {

    override fun doWork() {
        val now = clock.currentDateTime()
        val backlog = shipbobShipmentPushStore.loadBacklog(pageSize = PAGE_SIZE)
        ShipbobShipmentPushMetrics.recordOldestPushableBoxAge(
            backlog.oldestPushableBoxCreatedAt?.let { Duration(it, now).standardSeconds } ?: 0L,
        )
        ShipbobShipmentPushMetrics.recordBacklogBoxes(BacklogKind.PUSHABLE, backlog.pushableBoxCount)
        ShipbobShipmentPushMetrics.recordBacklogBoxes(BacklogKind.PENDING_DELIVERY, backlog.pendingDeliveryBoxCount)
        if (!settings.get(ENABLE_SHIPBOB_SHIPMENT_PUSH_261112)) {
            logger.info("ShipBob shipment push is paused, not publishing push jobs")
            return
        }
        if (backlog.fulfillmentRequestTokens.isEmpty()) {
            return
        }

        backlog.fulfillmentRequestTokens.chunked(JOB_BATCH_SIZE).forEach { batch ->
            jobPublisher.publishInBatch(batch.map { ShipbobShipmentPushJob(it) })
        }
        logger.info(
            "Published ShipBob shipment push jobs",
            mapOf(
                "fulfillmentRequestCount" to backlog.fulfillmentRequestTokens.size,
                "pushableBoxCount" to backlog.pushableBoxCount,
                "pendingDeliveryBoxCount" to backlog.pendingDeliveryBoxCount,
            ),
        )
    }
}
