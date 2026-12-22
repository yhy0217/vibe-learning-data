package com.faire.vendor.sapient.jobs

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.shipments.backend_views.ShipmentTrackingIdentifiers
import com.faire.shipments.shipment_tracking.SapientShipmentTrackingUpdater
import com.faire.shipping.persistence.ShipmentTrackingOwnerBucketRouter
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Locale
import javax.persistence.OptimisticLockException

private val logger = Logger.getLogger(ProductArea.SAPIENT)

private fun normalizeCaseInsensitiveIdentifier(identifier: String): String {
    // These identifiers are matched by case-insensitive DB columns, so batch lookups must
    // normalize both request values and DB-returned values to preserve the previous behavior.
    return identifier.uppercase(Locale.ROOT)
}

@TagProductArea(ProductArea.SAPIENT)
@Singleton
internal class SapientTrackerEventJobHandler @Inject constructor(
    private val sapientShipmentTrackingUpdater: SapientShipmentTrackingUpdater,
    private val clock: Clock,
    private val gson: Gson,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentTrackingOwnerBucketRouter: ShipmentTrackingOwnerBucketRouter,
) : JobHandler<SapientTrackerEventJob> {

    override fun handle(job: SapientTrackerEventJob): JobRun {
        val sapientWebhookEvents = job.sapientWebhookBody

        try {
            shipmentTrackingOwnerBucketRouter.forEachTrackingOwnerBucket(
                items = sapientWebhookEvents,
                identifiersOf = { ShipmentTrackingIdentifiers(it.trackingNumber, it.shipmentId) },
            ) { bucket -> updateShipments(bucket) }
        } catch (e: OptimisticLockException) {
            val sapientTrackerEventsJson = gson.toJson(sapientWebhookEvents)

            // In case Intersoft Sapient sends a burst of Tracker updates for different shipments in the same brand order,
            // which can cause lock contention when trying to update their parent DbBrandOrder, we try updating again later.
            // The default timeout on `JobRun.tryLater()` includes jitter which should cause the conflicting jobs to run at
            // slightly different times, preventing the same jobs from conflicting later.
            logger.warn(
                "OptimisticLockException occurred when updating shipment for"
                    + " Sapient tracking webhook events $sapientTrackerEventsJson",
            )

            return JobRun.tryLater(
                message = e.message,
                cause = e,
            )
        }

        return JobRun.done()
    }

    private fun updateShipments(sapientWebhookEvents: List<SapientWebhookEvent>) {
        transactor.callPrimary { session ->
            val trackingCodes = sapientWebhookEvents.map { it.trackingNumber!! }.distinct()
            val vendorShipmentIds = sapientWebhookEvents.map { it.shipmentId!! }.distinct()
            logger.info("Handling SapientTrackerEventJob [Event tracking number(s)=$trackingCodes]")

            val trackingCodeToDbShipmentAndDbShipmentTrackerMap = getTrackingCodeToDbShipmentAndDbShipmentTrackerMap(
                session = session,
                trackingCodes = trackingCodes,
            )
            val vendorShipmentIdToDbShipmentAndDbShipmentTrackerMap =
                getVendorShipmentIdToDbShipmentAndDbShipmentTrackerMap(
                    session = session,
                    vendorShipmentIds = vendorShipmentIds,
                )

            updateShipmentByTrackingCodeOrVendorShipmentId(
                session = session,
                sapientWebhookEvents = sapientWebhookEvents,
                trackingCodeToDbShipmentAndDbShipmentTrackerMap = trackingCodeToDbShipmentAndDbShipmentTrackerMap,
                vendorShipmentIdToDbShipmentAndDbShipmentTrackerMap = vendorShipmentIdToDbShipmentAndDbShipmentTrackerMap,
            )
        }
    }

    private fun getTrackingCodeToDbShipmentAndDbShipmentTrackerMap(
        session: ReadSession,
        trackingCodes: List<String>,
    ): Map<String, List<Pair<DbShippingShipment, DbShipmentTracker?>>> {
        val now = clock.currentDateTime()
        val dbShipmentsByNormalizedTrackingCode = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
            session = session,
            trackingCodes = trackingCodes,
            now = now,
        ).groupBy { normalizeCaseInsensitiveIdentifier(it.trackingCode!!) }
        // Resolved up front so a webhook event's writes cannot change which tracker a later event for the
        // same shipment sees.
        val dbShipmentTrackersByShipmentId = ShipmentTrackerQueries.findMostValidByShipments(
            session = session,
            dbShipments = dbShipmentsByNormalizedTrackingCode.values.flatten(),
        )
        return trackingCodes.associateWith { trackingCode ->
            dbShipmentsByNormalizedTrackingCode[normalizeCaseInsensitiveIdentifier(trackingCode)]
                .orEmpty()
                .map { it to dbShipmentTrackersByShipmentId[it.id] }
        }
    }

    private fun getVendorShipmentIdToDbShipmentAndDbShipmentTrackerMap(
        session: ReadSession,
        vendorShipmentIds: List<String>,
    ): Map<String, List<Pair<DbShippingShipment, DbShipmentTracker>>> {
        val dbShipmentTrackersByNormalizedVendorShipmentId = ShipmentTrackerQueries.findByVendorShipmentIds(
            session = session,
            vendorShipmentIds = vendorShipmentIds,
        ).groupBy { normalizeCaseInsensitiveIdentifier(it.vendorShipmentId!!) }
        return vendorShipmentIds.associateWith { vendorShipmentId ->
            dbShipmentTrackersByNormalizedVendorShipmentId[normalizeCaseInsensitiveIdentifier(vendorShipmentId)]
                .orEmpty()
                .map { it.shipment to it }
        }
    }

    private fun updateShipmentByTrackingCodeOrVendorShipmentId(
        session: WriteSession,
        sapientWebhookEvents: List<SapientWebhookEvent>,
        trackingCodeToDbShipmentAndDbShipmentTrackerMap:
        Map<String, List<Pair<DbShippingShipment, DbShipmentTracker?>>>,
        vendorShipmentIdToDbShipmentAndDbShipmentTrackerMap:
        Map<String, List<Pair<DbShippingShipment, DbShipmentTracker>>>,
    ) {
        for (event in sapientWebhookEvents) {
            // Sapient webhook events have been validated to have trackingNumber not null
            val dbShipmentsAndDbShipmentTrackersFromTrackingNumber =
                trackingCodeToDbShipmentAndDbShipmentTrackerMap[event.trackingNumber!!] ?: listOf()
            // Sapient webhook events have been validated to have shipmentId not null
            val dbShipmentsAndDbShipmentTrackersFromVendorShipmentId =
                vendorShipmentIdToDbShipmentAndDbShipmentTrackerMap[event.shipmentId!!] ?: listOf()

            val existsElementsFromTrackingNumber = dbShipmentsAndDbShipmentTrackersFromTrackingNumber.isNotEmpty()
            val existsElementsFromVendorShipmentId = dbShipmentsAndDbShipmentTrackersFromVendorShipmentId.isNotEmpty()

            // We prioritize fetching dbShipments and dbShipmentTrackers from tracking number over vendor shipment id
            val dbShipmentsAndDbShipmentTrackers = when {
                existsElementsFromTrackingNumber -> dbShipmentsAndDbShipmentTrackersFromTrackingNumber
                existsElementsFromVendorShipmentId -> dbShipmentsAndDbShipmentTrackersFromVendorShipmentId
                else -> {
                    logger.info("Webhook could not find shipment for vendorShipmentId ${event.shipmentId}")
                    null
                }
            } ?: return

            for ((dbShipment, dbShipmentTracker) in dbShipmentsAndDbShipmentTrackers) {
                sapientShipmentTrackingUpdater.update(session, dbShipment, dbShipmentTracker, event)
                // Depending on how we queried for the dbShipment and dbShipmentTracker, we want to log different origins
                if (existsElementsFromTrackingNumber) {
                    logger.info("Webhook updated DbShipment ${dbShipment.token} via the shipments table")
                } else {
                    logger.info("Webhook updated DbShipment ${dbShipment.token} via the shipment_trackers table")
                }
            }
        }
    }
}
