package com.faire.vendor.sapient.shipment_tracking

import com.faire.common.filterNotNullValues
import com.faire.core.event.EventPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.data.Shipment.TrackingStatus.AVAILABLE_FOR_PICKUP
import com.faire.proto.data.Shipment.TrackingStatus.CANCELLED
import com.faire.proto.data.Shipment.TrackingStatus.DELIVERED
import com.faire.proto.data.Shipment.TrackingStatus.ERROR
import com.faire.proto.data.Shipment.TrackingStatus.FAILURE
import com.faire.proto.data.Shipment.TrackingStatus.IN_TRANSIT
import com.faire.proto.data.Shipment.TrackingStatus.OUT_FOR_DELIVERY
import com.faire.proto.data.Shipment.TrackingStatus.PRE_TRANSIT
import com.faire.proto.data.Shipment.TrackingStatus.RETURN_TO_SENDER
import com.faire.proto.data.Shipment.TrackingStatus.UNDEFINED
import com.faire.proto.data.Shipment.TrackingStatus.UNKNOWN
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.ROYAL_MAIL
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.SAPIENT
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater.ShipmentTrackingUpdate
import com.faire.shipments.shipment_tracking.SapientShipmentTrackingUpdater
import com.faire.shipments.shipment_tracking.ThirdPartyShipmentTrackingResolver.carrierToThirdPartyTrackingUrlMap
import com.faire.shipments.shipment_tracking.vendor.extensions.getValidUpdatedAt
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.sapient.api.SapientClient.Companion.ROYALMAIL_CARRIER_CODE
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SAPIENT)

/**
 * Real implementation of [SapientShipmentTrackingUpdater].
 */
@Singleton
internal class RealSapientShipmentTrackingUpdater @Inject constructor(
    private val clock: Clock,
    private val shipmentTrackerFactory: DbShipmentTrackerFactory,
    private val eventPublisher: EventPublisher,
) : SapientShipmentTrackingUpdater {
    override fun update(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        dbShipmentTracker: DbShipmentTracker?,
        sapientWebhookEvent: SapientWebhookEvent,
    ) {
        // Carrier from the webhook event should be the Sapient carrier code for Royalmail
        if (sapientWebhookEvent.carrierCode != ROYALMAIL_CARRIER_CODE) {
            logger.error(
                "Carrier code from Sapient webhook event "
                    + "does not match Royalmail carrier code: ${sapientWebhookEvent.carrierCode}",
            )

            return
        }

        val shipmentUpdateData = ShipmentTrackingUpdate(
            shipmentToken = dbShipment.token,
            failedAt = dbShipment.failedAt,
        )

        val sapientShipmentTracker = sapientWebhookEvent.toShipmentTracker()
        if (shouldUpdateShipment(session, dbShipment, dbShipmentTracker, sapientShipmentTracker)) {
            logger.info("Creating or updating DbShipmentTracker for shipment ${dbShipment.token}")
            updateShipmentTracker(session, dbShipment, sapientShipmentTracker)
            updateDbShipment(sapientShipmentTracker, shipmentUpdateData)
        }
    }

    private fun updateDbShipment(
        sapientTracker: ShipmentTracker,
        shipmentUpdateData: ShipmentTrackingUpdate,
    ) {
        logger.info(
            message = "Applying shipment update using shipmentTrackingUpdate Data",
            metadata = mapOf(
                "shipmentToken" to shipmentUpdateData.shipmentToken,
                "failedAt" to shipmentUpdateData.failedAt?.toString(),
            ).filterNotNullValues(),
        )

        eventPublisher.publish(
            ShipmentTrackingUpdateEvent(
                shipmentToken = shipmentUpdateData.shipmentToken,
                shipmentTrackingVendor = SAPIENT,
                sapientTracker = sapientTracker,
            ),
        )
    }

    private fun shouldUpdateShipment(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        dbShipmentTracker: DbShipmentTracker?,
        sapientShipmentTracker: ShipmentTracker,
    ): Boolean {
        // If shipment does not have a tracker, we should update the shipment
        if (dbShipmentTracker == null) return true

        val now = clock.currentDateTime()
        // Check each tracking detail to see if we should update the shipment
        for (trackingDetail in sapientShipmentTracker.trackingDetails) {
            if (trackingDetail.status == null || trackingDetail.updatedAt == null) {
                continue
            }

            val updatedAt = trackingDetail.getValidUpdatedAt(now, dbShipment.token)
            val result = when (trackingDetail.status!!) {
                OUT_FOR_DELIVERY,
                IN_TRANSIT,
                -> isShipmentStatusOutdated(dbShipment.trackingStatus, trackingDetail.status)
                    || dbShipment.inTransitAt == null
                    || updatedAt.isAfter(dbShipment.inTransitAt)
                DELIVERED -> true // Always update delivered status
                FAILURE -> dbShipment.failedAt == null || updatedAt.isAfter(dbShipment.failedAt)
                RETURN_TO_SENDER,
                AVAILABLE_FOR_PICKUP,
                CANCELLED,
                ERROR,
                PRE_TRANSIT,
                UNDEFINED,
                UNKNOWN,
                -> isShipmentStatusOutdated(dbShipment.trackingStatus, trackingDetail.status)
            }

            if (result) {
                return true
            }
        }

        return false
    }

    private fun isShipmentStatusOutdated(
        currentStatus: TrackingStatus?,
        newStatus: TrackingStatus?,
    ): Boolean {
        return currentStatus == null || (newStatus != null && currentStatus < newStatus)
    }

    private fun updateShipmentTracker(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        sapientShipmentTracker: ShipmentTracker,
    ) {
        val royalMailTrackingUrl = carrierToThirdPartyTrackingUrlMap[ROYAL_MAIL]

        // Creating or updating the shipment tracker also updates the shipment tracking status
        shipmentTrackerFactory.createOrUpdate(
            session = session,
            trackingCode = sapientShipmentTracker.trackingCode,
            carrier = ROYAL_MAIL,
            vendor = SAPIENT,
            vendorTrackerId = null,
            vendorShipmentId = sapientShipmentTracker.vendorShipmentId,
            status = sapientShipmentTracker.status ?: UNKNOWN,
            shipment = dbShipment,
            trackingUrl = royalMailTrackingUrl,
            shipmentTracker = sapientShipmentTracker,
            now = clock.currentDateTime(),
        )
    }
}
