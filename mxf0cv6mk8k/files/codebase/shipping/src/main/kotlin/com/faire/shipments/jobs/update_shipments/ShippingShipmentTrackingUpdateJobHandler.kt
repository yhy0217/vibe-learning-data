package com.faire.shipments.jobs.update_shipments

import com.faire.common.filterNotNullValues
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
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
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status
import com.faire.proto.easypost.EasyPostTracker.Status.available_for_pickup
import com.faire.proto.easypost.EasyPostTracker.Status.cancelled
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTracker.Status.failure
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTracker.Status.out_for_delivery
import com.faire.proto.easypost.EasyPostTracker.Status.pre_transit
import com.faire.proto.easypost.EasyPostTracker.Status.return_to_sender
import com.faire.proto.easypost.EasyPostTracker.Status.unknown
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.factory.BrandProvidedTrackingCodeValidity
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.IssueType
import com.faire.shipments.shipment_tracking.vendor.extensions.getValidUpdatedAt
import com.faire.shipments.shipment_updates.ShipmentAdvancer
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ShippingShipmentTrackingUpdateJobHandler @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentAdvancer: ShipmentAdvancer,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
    private val settings: Settings,
) : JobHandler<ShipmentTrackingUpdateJob> {

    override fun handle(job: ShipmentTrackingUpdateJob): JobRun {
        val shipmentUpdateEvent = job.event

        try {
            processShipmentTrackingUpdateEvent(shipmentUpdateEvent)
        } catch (e: OptimisticLockException) {
            logger.warn("OptimisticLockException occurred when updating shipment token ${shipmentUpdateEvent.shipmentToken}")
            return JobRun.tryLater(
                message = e.message,
                cause = e,
            )
        }

        return JobRun.done()
    }

    private fun processShipmentTrackingUpdateEvent(
        shipmentUpdateEvent: ShipmentTrackingUpdateEvent,
    ) {
        if (shouldLogDebug()) {
            logger.info(
                message = "Processing ShipmentTrackingUpdateEvent",
                metadata = mapOf(
                    "shipmentToken" to shipmentUpdateEvent.shipmentToken,
                    "shipmentTrackingVendor" to shipmentUpdateEvent.shipmentTrackingVendor.name,
                    "hasEasyPostTracker" to (shipmentUpdateEvent.easyPostTracker != null),
                    "hasSapientTracker" to (shipmentUpdateEvent.sapientTracker != null),
                    "provider" to shipmentUpdateEvent.provider?.name,
                    "deliveryEtaAt" to shipmentUpdateEvent.deliveryEtaAt?.toString(),
                    "easyPostTrackerId" to shipmentUpdateEvent.easyPostTracker?.id,
                    "easyPostShipmentId" to shipmentUpdateEvent.easyPostTracker?.shipment_id,
                    "easyPostStatus" to shipmentUpdateEvent.easyPostTracker?.status?.name,
                    "sapientVendorTrackerId" to shipmentUpdateEvent.sapientTracker?.vendorTrackerId,
                    "sapientVendorShipmentId" to shipmentUpdateEvent.sapientTracker?.vendorShipmentId,
                    "sapientStatus" to shipmentUpdateEvent.sapientTracker?.status?.name,
                ).filterNotNullValues(),
            )
        }

        // Must run before the write transaction — the first DB access locks the route.
        shipmentOwnerRouter.routeByShipmentOwner(shipmentUpdateEvent.shipmentToken)

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentUpdateEvent.shipmentToken)

            if (shipmentUpdateEvent.shipmentTrackingVendor == EASY_POST) {
                if (shipmentUpdateEvent.easyPostTracker != null) {
                    if (shouldLogDebug()) {
                        logger.info(
                            message = "Applying EASY_POST ShipmentTrackingUpdateEvent to shipment",
                            metadata = mapOf(
                                "shipmentToken" to shipmentUpdateEvent.shipmentToken,
                                "easyPostTrackerId" to shipmentUpdateEvent.easyPostTracker?.id,
                                "easyPostShipmentId" to shipmentUpdateEvent.easyPostTracker?.shipment_id,
                                "easyPostStatus" to shipmentUpdateEvent.easyPostTracker?.status?.name,
                                "trackingDetailsCount" to shipmentUpdateEvent.easyPostTracker?.tracking_details?.size,
                            ).filterNotNullValues(),
                        )
                    }
                    dbShipment.provider = shipmentUpdateEvent.provider
                    dbShipment.deliveryEtaAt = shipmentUpdateEvent.deliveryEtaAt
                    dbShipment.easyPostTracker = shipmentUpdateEvent.easyPostTracker
                    val brandOwnerToken = dbShipment.brandOwnerToken()
                    if (brandOwnerToken != null &&
                        settings.get(brandOwnerToken, ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129)
                    ) {
                        BrandProvidedTrackingCodeValidity.refresh(session, dbShipment)
                    }
                    session.update(dbShipment)
                    updateEasypostShipment(session, dbShipment, shipmentUpdateEvent.easyPostTracker!!)
                } else if (shouldLogDebug()) {
                    logger.warn(
                        message = "Skipping EASY_POST ShipmentTrackingUpdateEvent due to missing easyPostTracker",
                        metadata = mapOf(
                            "shipmentToken" to shipmentUpdateEvent.shipmentToken,
                            "shipmentTrackingVendor" to shipmentUpdateEvent.shipmentTrackingVendor.name,
                        ).filterNotNullValues(),
                    )
                }
            } else {
                if (shipmentUpdateEvent.sapientTracker != null) {
                    if (shouldLogDebug()) {
                        logger.info(
                            message = "Applying non-EASY_POST ShipmentTrackingUpdateEvent to shipment",
                            metadata = mapOf(
                                "shipmentToken" to shipmentUpdateEvent.shipmentToken,
                                "shipmentTrackingVendor" to shipmentUpdateEvent.shipmentTrackingVendor.name,
                                "sapientVendorTrackerId" to shipmentUpdateEvent.sapientTracker?.vendorTrackerId,
                                "sapientVendorShipmentId" to shipmentUpdateEvent.sapientTracker?.vendorShipmentId,
                                "sapientTrackingDetailsCount" to shipmentUpdateEvent.sapientTracker?.trackingDetails?.size,
                            ).filterNotNullValues(),
                        )
                    }
                    updateSapientShipment(session, dbShipment, shipmentUpdateEvent.sapientTracker!!)
                } else if (shouldLogDebug()) {
                    logger.warn(
                        message = "Skipping non-EASY_POST ShipmentTrackingUpdateEvent due to missing sapientTracker",
                        metadata = mapOf(
                            "shipmentToken" to shipmentUpdateEvent.shipmentToken,
                            "shipmentTrackingVendor" to shipmentUpdateEvent.shipmentTrackingVendor.name,
                        ).filterNotNullValues(),
                    )
                }
            }
        }
    }

    private fun updateEasypostShipment(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        easyPostTracker: EasyPostTracker,
    ) {
        val now = clock.currentDateTime()
        val trackingDetails = easyPostTracker.tracking_details
        var processedLastEasyPostStatus = false
        var skippedTrackingDetailsWithoutStatusOrDatetime = 0
        for (detail in trackingDetails) {
            val status = detail.status
            if (status == easyPostTracker.status) {
                processedLastEasyPostStatus = true
            }
            if (status != null && detail.datetime != null) {
                val date = detail.getValidUpdatedAt(now, dbShipment.token)
                handleEasyPostTrackerStatus(session, dbShipment, status, date)
            } else {
                skippedTrackingDetailsWithoutStatusOrDatetime++
            }
        }
        if (shouldLogDebug()) {
            logger.info(
                message = "Processed EasyPost tracking details for shipment update",
                metadata = mapOf(
                    "shipmentToken" to dbShipment.token,
                    "easyPostTrackerId" to easyPostTracker.id,
                    "easyPostShipmentId" to easyPostTracker.shipment_id,
                    "easyPostStatus" to easyPostTracker.status?.name,
                    "trackingDetailsCount" to trackingDetails.size,
                    "skippedTrackingDetailsWithoutStatusOrDatetime" to skippedTrackingDetailsWithoutStatusOrDatetime,
                    "processedLastEasyPostStatus" to processedLastEasyPostStatus,
                ).filterNotNullValues(),
            )
        }
        val lastEasyPostStatus = easyPostTracker.status
        if (!processedLastEasyPostStatus && lastEasyPostStatus != null) {
            // If the current status is not in tracking details we force it to be processed with current time.
            logger.info(
                message = "Could not find current status in tracking details for" +
                    " [shipmentToken=${dbShipment.token}]. Processing current status.",
                metadata = mapOf(
                    "trackingCode" to easyPostTracker.tracking_code,
                    "vendorTrackerId" to easyPostTracker.id,
                    "vendorShipmentId" to easyPostTracker.shipment_id,
                    "trackingDetail" to easyPostTracker.tracking_details,
                ).filterNotNullValues(),
            )
            handleEasyPostTrackerStatus(session, dbShipment, lastEasyPostStatus, now)
        }
    }

    private fun handleEasyPostTrackerStatus(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        status: Status,
        date: DateTime,
    ) {
        when (status) {
            out_for_delivery,
            in_transit,
            -> shipmentAdvancer.advanceToInTransit(session, dbShipment, date)
            delivered -> shipmentAdvancer.advanceToDelivered(session, dbShipment, date)
            failure -> {
                if (dbShipment.failedAt == null || date.isAfter(dbShipment.failedAt)) {
                    dbShipment.failedAt = date
                }
            }
            return_to_sender -> {
                if (dbShipment.returnedAt == null || date.isAfter(dbShipment.returnedAt)) {
                    dbShipment.returnedAt = date
                    ShipmentIssueDetectedMetric.record(IssueType.RETURN_TO_SENDER)
                }
            }
            available_for_pickup,
            pre_transit,
            cancelled,
            unknown,
            Status.error,
            -> Unit
        }
    }

    private fun updateSapientShipment(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        sapientTracker: ShipmentTracker,
    ) {
        val now = clock.currentDateTime()
        // Use status and datetime from the tracking details
        for (trackingDetail in sapientTracker.trackingDetails) {
            if (trackingDetail.status == null || trackingDetail.updatedAt == null) {
                logger.info(
                    message = "Skipping for shipment: [shipmentToken=${dbShipment.token}] " +
                        "due to missing status or update timestamp",
                    metadata = mapOf(
                        "trackingCode" to sapientTracker.trackingCode,
                        "vendorShipmentId" to sapientTracker.vendorShipmentId,
                        "trackingDetail" to trackingDetail,
                    ).filterNotNullValues(),
                )

                continue
            }

            val updatedAt = trackingDetail.getValidUpdatedAt(now, dbShipment.token)
            handleSapientTrackerStatus(session, dbShipment, trackingDetail.status!!, updatedAt)
        }
    }

    private fun handleSapientTrackerStatus(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        status: Shipment.TrackingStatus,
        date: DateTime,
    ) {
        when (status) {
            OUT_FOR_DELIVERY,
            IN_TRANSIT,
            -> shipmentAdvancer.advanceToInTransit(session, dbShipment, date)
            DELIVERED -> shipmentAdvancer.advanceToDelivered(session, dbShipment, date)
            FAILURE -> {
                if (dbShipment.failedAt == null || date.isAfter(dbShipment.failedAt)) {
                    dbShipment.failedAt = date
                }
            }
            RETURN_TO_SENDER,
            AVAILABLE_FOR_PICKUP,
            CANCELLED,
            ERROR,
            PRE_TRANSIT,
            UNDEFINED,
            UNKNOWN,
            -> Unit
        }
    }

    private fun shouldLogDebug(): Boolean {
        return env.isStagingOrPrereleaseOrTest
    }
}
