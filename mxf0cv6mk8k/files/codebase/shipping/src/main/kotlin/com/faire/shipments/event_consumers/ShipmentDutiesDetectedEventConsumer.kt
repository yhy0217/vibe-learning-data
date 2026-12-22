package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTracker.Status.unknown
import com.faire.proto.shipping.api.ShipmentIssueType.DUTIES_PAYMENT_REQUESTED
import com.faire.settings.Settings
import com.faire.settings.ShipmentSetting.SHIPMENT_ISSUE_DETECT_ENABLED_260310
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.ShipmentDutiesDetectedEvent
import com.faire.shipments.ShipmentIssueDetectionService
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.IssueType
import com.faire.shipping.persistence.ShipmentOwnerRouter
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDutiesDetectedEventConsumer @Inject constructor(
    private val shipmentIssueDetectionService: ShipmentIssueDetectionService,
    private val settings: Settings,
    private val clock: Clock,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbShipmentIssueFactory: DbShipmentIssue.Factory,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : BatchEventConsumer<ShipmentDutiesDetectedEvent> {
    override fun consumeBatch(events: List<ShipmentDutiesDetectedEvent>) {
        if (!settings.get(SHIPMENT_ISSUE_DETECT_ENABLED_260310)) return

        shipmentOwnerRouter.forEachShipmentOwnerBucket(events, { it.shipmentToken }) { bucket ->
            transactor.callPrimary { session ->
                for (event in bucket) {
                    logger.info(
                        "Duties detected event triggered",
                        mapOf("shipmentToken" to event.shipmentToken.id),
                    )
                    val tracker = event.easyPostTracker
                    if (tracker == null) {
                        logger.info(
                            "Duties detected event skipped due to missing tracker",
                            mapOf("shipmentToken" to event.shipmentToken.id),
                        )
                        continue
                    }

                    val messages = tracker.tracking_details
                        .filter { it.status in setOf(in_transit, unknown) }
                        .map { it.message }

                    if (shipmentIssueDetectionService.hasDutiesMessageToProcess(
                            session = session,
                            shipmentToken = event.shipmentToken,
                            messages = messages,
                        )
                    ) {
                        logger.info(
                            "Duties message found for shipment",
                            mapOf("shipmentToken" to event.shipmentToken.id),
                        )
                        dbShipmentIssueFactory.create(
                            session = session,
                            shipmentToken = event.shipmentToken,
                            issueType = DUTIES_PAYMENT_REQUESTED,
                            detectedAt = clock.currentDateTime(),
                        )
                        ShipmentIssueDetectedMetric.record(IssueType.DUTIES_PAYMENT_REQUESTED)
                        logger.info(
                            "Created duties shipment issue in database",
                            mapOf("shipmentToken" to event.shipmentToken.id),
                        )
                    } else {
                        logger.info(
                            "No duties message found for shipment",
                            mapOf("shipmentToken" to event.shipmentToken.id),
                        )
                    }
                }
            }
        }
    }
}
