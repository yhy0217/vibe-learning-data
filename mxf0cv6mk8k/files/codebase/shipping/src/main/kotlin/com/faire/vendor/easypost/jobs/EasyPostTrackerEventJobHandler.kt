package com.faire.vendor.easypost.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostTracker
import com.faire.shipments.FetchShipmentDataEvent
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostTrackerEventJobHandler
@Inject
constructor(
    private val easyPostShipmentTrackingUpdater: EasyPostShipmentTrackingUpdater,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val gson: Gson,
    private val eventPublisher: EventPublisher,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : JobHandler<EasyPostTrackerEventJob> {

    override fun handle(job: EasyPostTrackerEventJob): JobRun {
        val easyPostTracker = job.trackerEvent.result!!
        val easyPostShipmentId = easyPostTracker.shipment_id
        val easyPostTrackerId = easyPostTracker.id
        val easyPostTrackerJson = gson.toJson(easyPostTracker)

        try {
            when {
                // SWF shipments created through EasyPost have easyPostShipmentId
                easyPostShipmentId != null -> {
                    shipmentOwnerRouter.forEachEasyPostShipmentOwnerBucket(listOf(easyPostShipmentId)) {
                        updateShipmentViaEasyPostShipmentId(easyPostShipmentId, easyPostTracker)
                    }
                }
                // SOYO shipments have the easyPostTrackerId updated by [UpdateOrderShipmentJob]
                easyPostTrackerId != null -> {
                    val updatedShipmentTokens = shipmentOwnerRouter
                        .forEachEasyPostTrackerOwner(easyPostTrackerId) {
                            updateShipmentViaEasyPostTrackerId(
                                easyPostTrackerId = easyPostTrackerId,
                                easyPostTracker = easyPostTracker,
                            )
                        }
                        .flatten()
                        .distinct()
                    eventPublisher.publish(event = FetchShipmentDataEvent(updatedShipmentTokens))
                }
                else -> {
                    return JobRun.done()
                }
            }
        } catch (e: OptimisticLockException) {
            // EasyPost may send a burst of Tracker updates for different shipments in the same brand order, which can cause
            // lock contention when trying to update their parent DbBrandOrder. In that case, we try updating again later.
            // The default timeout on `JobRun.tryLater()` includes jitter which should cause the conflicting jobs to run at
            // slightly different times, preventing the same jobs from conflicting later.
            logger.warn("OptimisticLockException occurred when updating shipment for tracker $easyPostTrackerJson")
            return JobRun.tryLater(
                message = e.message,
                cause = e,
            )
        }

        return JobRun.done()
    }

    private fun updateShipmentViaEasyPostShipmentId(easyPostShipmentId: String, easyPostTracker: EasyPostTracker) {
        transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId)
            if (dbShipments.isEmpty()) {
                // Use the DbShipmentTrackers table to update the DbShipment and DbShipmentTracker(s)
                val dbShipmentTrackers = ShipmentTrackerQueries.findByVendorShipmentId(session, easyPostShipmentId)
                val dbShipmentTracker = dbShipmentTrackers.singleOrNull()

                if (dbShipmentTracker == null) {
                    logger.info("Webhook could not find shipment for easyPostShipmentId $easyPostShipmentId")
                    return@callPrimary
                }

                easyPostShipmentTrackingUpdater.update(
                    session,
                    dbShipmentTracker.shipment,
                    dbShipmentTracker,
                    easyPostTracker,
                )
                logger.info(
                    "Webhook updated DbShipment ${dbShipmentTracker.shipment.token} via the shipment_trackers table",
                )
            }
            // Resolved up front so the updater's writes cannot change which tracker a later iteration sees.
            val dbShipmentTrackersByShipmentId =
                ShipmentTrackerQueries.findMostValidByShipments(session, dbShipments)
            for (dbShipment in dbShipments) {
                // Use the DbShipments table to update the DbShipment and DbShipmentTracker(s)
                val dbShipmentTracker = dbShipmentTrackersByShipmentId[dbShipment.id]
                easyPostShipmentTrackingUpdater.update(session, dbShipment, dbShipmentTracker, easyPostTracker)
                logger.info("Webhook updated DbShipment ${dbShipment.token} via the shipments table")
            }
        }
    }

    private fun updateShipmentViaEasyPostTrackerId(
        easyPostTrackerId: String,
        easyPostTracker: EasyPostTracker,
    ): List<Token<SHIPMENT>> {
        return transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTrackerId)
            if (dbShipments.isEmpty()) {
                // Use the DbShipmentTrackers table to update the DbShipment and DbShipmentTracker(s)
                val dbShipmentTrackers = ShipmentTrackerQueries.findByVendorTrackerId(session, easyPostTrackerId)
                for (dbShipmentTracker in dbShipmentTrackers) {
                    easyPostShipmentTrackingUpdater.update(
                        session,
                        dbShipmentTracker.shipment,
                        dbShipmentTracker,
                        easyPostTracker,
                    )
                    logger.info(
                        "Webhook updated DbShipment ${dbShipmentTracker.shipment.token} " +
                            "via EasyPost Tracker ID $easyPostTrackerId",
                    )
                }
                return@callPrimary dbShipmentTrackers.map { it.shipment.token }
            } else {
                // Use the DbShipments table to update the DbShipment and DbShipmentTracker(s)
                // Resolved up front so the updater's writes cannot change which tracker a later iteration sees.
                val dbShipmentTrackersByShipmentId =
                    ShipmentTrackerQueries.findMostValidByShipments(session, dbShipments)
                for (dbShipment in dbShipments) {
                    val dbShipmentTracker = dbShipmentTrackersByShipmentId[dbShipment.id]
                    easyPostShipmentTrackingUpdater.update(session, dbShipment, dbShipmentTracker, easyPostTracker)
                    logger.info("Webhook updated DbShipment ${dbShipment.token} via EasyPost Tracker ID $easyPostTrackerId")
                }
                return@callPrimary dbShipments.map { it.token }
            }
        }
    }
}
