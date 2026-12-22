package com.faire.shipping.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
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
import com.faire.proto.data.Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.settings.Settings
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackerDetectionSkipPolicy
import com.faire.shipments.backend_views.DbShipmentReplicatedView.Companion.getOriginCountry
import com.faire.shipments.factory.ShipmentTrackingServiceFactory
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import com.faire.shipments.metrics.LastUpdatedAtBucket
import com.faire.shipments.metrics.ShipmentTrackerRefreshDecisionMetric
import com.faire.shipments.service.MultiParcelLookupShipment
import com.faire.shipments.service.MultiParcelShipmentAssociatedShipmentLookupService
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater
import com.faire.shipments.shipment_tracking.vendor.extensions.hasValidTrackerStatus
import com.faire.shipments.shipment_tracking.vendor.extensions.toEasyPostTracker
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpdateOrderShipmentJobHandler @Inject constructor(
    private val easyPostShipmentTrackingUpdater: EasyPostShipmentTrackingUpdater,
    private val shipmentTrackingServiceFactory: ShipmentTrackingServiceFactory,
    private val settings: Settings,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val env: Env,
    private val associatedShipmentLookupService: MultiParcelShipmentAssociatedShipmentLookupService,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : JobHandler<UpdateOrderShipmentJob> {

    override fun handle(job: UpdateOrderShipmentJob): JobRun {
        return handleViaShipmentTracker(job)
    }

    private fun updateTrackerCreationFailedAt(
        session: WriteSession,
        shipmentToken: Token<SHIPMENT>,
        failedAt: DateTime,
    ) {
        val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
        dbShipment.trackerCreationFailedAt = failedAt
        session.update(dbShipment)
    }

    private fun getShipmentTracker(
        shipmentCarrier: ShipmentCarrier?,
        vendorTrackerId: String?,
    ): ShipmentTracker? {
        vendorTrackerId ?: return null
        return shipmentTrackingServiceFactory.getShipmentTrackingService(shipmentCarrier)
            ?.getTracker(shipmentCarrier?.toShipmentTrackingCarrier(), vendorTrackerId)
    }

    private fun getOrCreateShipmentTracker(
        shipmentTrackingData: ShipmentTrackingData,
        shipmentCarrier: ShipmentCarrier?,
    ): ShipmentTracker? {
        return shipmentTrackingServiceFactory.getShipmentTrackingService(shipmentCarrier)
            ?.getOrCreateTracker(shipmentTrackingData)
    }

    private fun handleViaShipmentTracker(job: UpdateOrderShipmentJob): JobRun {
        logger.info("Handling UpdateOrderShipmentJob [shipmentTokens=${job.shipmentTokens}]")
        val result = shipmentOwnerRouter.withShipmentOwnersRouting(job.shipmentTokens) {
            updateShipmentTrackers(job.shipmentTokens)
        }

        if (result.multiParcelShipments.isNotEmpty()) {
            associatedShipmentLookupService.lookupAndPersistAssociatedTrackingCodes(result.multiParcelShipments)
        }

        return if (result.allUpdateSuccessful) JobRun.done() else JobRun.retry()
    }

    private fun updateShipmentTrackers(shipmentTokens: List<Token<SHIPMENT>>): ShipmentTrackersUpdateResult {
        var allUpdateSuccessful = true
        var shouldLookupAssociatedShipments = true
        for (shipmentToken in shipmentTokens) {
            val shipmentTrackingData = transactor.callReplicaReadOnly { session ->
                val dbShipment = ShippingShipmentQueries.findByTokenOrNull(session, shipmentToken)
                if (dbShipment == null) {
                    logger.error("Couldn't find shipment [token=$shipmentToken]")
                    return@callReplicaReadOnly null
                }

                if (dbShipment.fulfillmentMethod !in listOf(
                        AUTO_REIMBURSEMENT,
                        THIRD_PARTY_BILLING,
                    )
                ) {
                    shouldLookupAssociatedShipments = false
                }

                val dbShipmentTracker =
                    ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)
                ShipmentTrackingData(
                    carrier = dbShipment.provider?.toClientString(),
                    brandProvidedCarrier = dbShipment.brandProvidedShippingProviderName,
                    originCountry = dbShipment.getOriginCountry(session),
                    shipmentToken = dbShipment.token.id,
                    shipmentUpdatedAt = dbShipment.updatedAt.millis,
                    trackingCode = dbShipment.trackingCode,
                    vendorShipmentId = dbShipmentTracker?.vendorShipmentId,
                    vendorTrackerId = dbShipmentTracker?.vendorTrackerId,
                    isShipWithFaire = dbShipment.isShipWithFaire,
                )
            } ?: continue

            if (shipmentTrackingData.trackingCode.isNullOrEmpty()) {
                logger.info("No trackingCode for $shipmentToken")
                continue
            }

            val shipmentCarrier = getShipmentCarrier(shipmentTrackingData)

            // TODO (virat) - delete EasyPost usage once SOYO_TRACKABILITY_TOGGLE_221017 is 100% live
            var vendorShipmentTracker = getOrCreateShipmentTracker(
                shipmentTrackingData = shipmentTrackingData,
                shipmentCarrier = shipmentCarrier,
            )

            if (vendorShipmentTracker == null) {
                logger.info("Not able to locate tracker for $shipmentToken with ${shipmentTrackingData.carrier}")
                transactor.callPrimary { session ->
                    updateTrackerCreationFailedAt(session, shipmentToken, clock.currentDateTime())
                }
                continue
            } else if (shouldUpdateShipmentTracker(vendorShipmentTracker, DateTime(shipmentTrackingData.shipmentUpdatedAt))) {
                vendorShipmentTracker = refreshTracker(
                    tracker = vendorShipmentTracker,
                    shipmentCarrier = shipmentCarrier,
                    previousVendorTrackerId = shipmentTrackingData.vendorTrackerId,
                )
            }

            // Sapient trackers are updated via the webhook, so we don't need to update them here.
            if (!isSapientTracker(vendorShipmentTracker)) {
                allUpdateSuccessful = allUpdateSuccessful && updateShipmentTrackingForEasyPost(
                    shipmentToken = shipmentToken,
                    shipmentTracker = vendorShipmentTracker,
                )
            }
        }

        return ShipmentTrackersUpdateResult(
            allUpdateSuccessful = allUpdateSuccessful,
            multiParcelShipments = if (shouldLookupAssociatedShipments) {
                associatedShipmentLookupService.findMultiParcelLookupShipments(shipmentTokens)
            } else {
                listOf()
            },
        )
    }

    private fun updateShipmentTrackingForEasyPost(
        shipmentToken: Token<SHIPMENT>,
        shipmentTracker: ShipmentTracker,
    ): Boolean {
        return transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbShipmentTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)
            // TODO (virat) - delete EasyPost usage once SOYO_TRACKABILITY_TOGGLE_221017 is 100% live
            easyPostShipmentTrackingUpdater.update(
                session = session,
                dbShipment = dbShipment,
                dbShipmentTracker = dbShipmentTracker,
                easyPostTracker = shipmentTracker.toEasyPostTracker(),
            )
        }
    }

    /**
     * A tracker created during this run already carries everything the vendor knows, so it is only re-read when the
     * vendor has not reported a status yet. EasyPost's reads lag creation, so reading one back immediately returns
     * TRACKER.NOT_FOUND. When the status is still unknown the re-read is worth attempting anyway; a miss is swallowed
     * by the fallback below and the tracker.created webhook delivers the status shortly after.
     */
    private fun refreshTracker(
        tracker: ShipmentTracker,
        shipmentCarrier: ShipmentCarrier?,
        previousVendorTrackerId: String?,
    ): ShipmentTracker {
        val wasCreatedThisRun = tracker.vendorTrackerId != previousVendorTrackerId
        if (wasCreatedThisRun && tracker.status != null && tracker.status != TrackingStatus.UNKNOWN) {
            return tracker
        }

        return getShipmentTracker(
            shipmentCarrier = shipmentCarrier,
            vendorTrackerId = tracker.vendorTrackerId,
        ) ?: tracker
    }

    private fun shouldUpdateShipmentTracker(originalTracker: ShipmentTracker, lastUpdatedAt: DateTime?): Boolean {
        // We do not need to update trackers from Sapient as they are updated via the webhook.
        if (isSapientTracker(originalTracker)) {
            return false
        }

        if (!env.isStagingOrPrerelease) {
            ShipmentTrackerRefreshDecisionMetric.increment(
                ShipmentTrackerRefreshDecisionMetric.Labels.STATUS withValue (originalTracker.status?.name ?: "NULL"),
                ShipmentTrackerRefreshDecisionMetric.Labels.LAST_UPDATED_AT_BUCKET withValue
                    LastUpdatedAtBucket.from(lastUpdatedAt, clock.currentDateTime()),
            )
            // We should also implement some logic here to either get tracker status via webhooks or some smarter
            // time-based refresh to avoid hammering EasyPost.
            return true
        }

        return isTrackerUpdateNeeded(lastUpdatedAt, originalTracker)
    }

    private fun getShipmentCarrier(shipmentTrackingData: ShipmentTrackingData): ShipmentCarrier? {
        if (ShipmentTrackerDetectionSkipPolicy.shouldSkipTrackerDetection(
                settings = settings,
                brandProvidedCarrier = shipmentTrackingData.brandProvidedCarrier,
                provider = shipmentTrackingData.carrier,
            )
        ) {
            return null
        }

        return ShipmentCarrier.fromClientString(shipmentTrackingData.carrier)
    }

    private fun isTrackerUpdateNeeded(lastUpdatedAt: DateTime?, shipmentTracker: ShipmentTracker): Boolean {
        // only pull tracker again if it's 2+ days old and in unknown status.
        return !(shipmentTracker.hasValidTrackerStatus()) &&
            (lastUpdatedAt == null || lastUpdatedAt < clock.currentDateTime().minusDays(2))
    }

    private fun isSapientTracker(shipmentTracker: ShipmentTracker): Boolean {
        return shipmentTracker.vendor == ShipmentTracker.ShipmentTrackingVendor.SAPIENT
    }
}

private data class ShipmentTrackersUpdateResult(
    val allUpdateSuccessful: Boolean,
    val multiParcelShipments: List<MultiParcelLookupShipment>,
)
