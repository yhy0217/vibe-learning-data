package com.faire.vendor.easypost.shipment_tracking

import com.faire.common.DateTimes
import com.faire.common.filterNotNullValues
import com.faire.core.env.Env
import com.faire.core.event.EventPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.TrackingStatus.UNDEFINED
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status.available_for_pickup
import com.faire.proto.easypost.EasyPostTracker.Status.cancelled
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTracker.Status.error
import com.faire.proto.easypost.EasyPostTracker.Status.failure
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTracker.Status.out_for_delivery
import com.faire.proto.easypost.EasyPostTracker.Status.pre_transit
import com.faire.proto.easypost.EasyPostTracker.Status.return_to_sender
import com.faire.proto.easypost.EasyPostTracker.Status.unknown
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.settings.EasyPostSetting.ENABLE_FUZZY_BRAND_PROVIDED_SHIPPING_PROVIDER_MATCH_260731
import com.faire.settings.Settings
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentDutiesDetectedEvent
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater
import com.faire.shipments.shipment_tracking.EasyPostShipmentTrackingUpdater.ShipmentTrackingUpdate
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTrackingCarrier
import com.faire.shipments.shipment_tracking.vendor.extensions.toTrackingStatus
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostInferredProviderFuzzyMatchMetric
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostInferredProviderFuzzyMatchMetric.Labels.MATCH_RESULT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Updates the shipment tracking information received from EasyPost.
 */
@Singleton
internal class RealEasyPostShipmentTrackingUpdater @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    private val shipmentTrackerFactory: DbShipmentTrackerFactory,
    private val eventPublisher: EventPublisher,
    private val settings: Settings,
) : EasyPostShipmentTrackingUpdater {
    override fun update(
        session: WriteSession,
        dbShipment: DbShippingShipment?,
        dbShipmentTracker: DbShipmentTracker?,
        easyPostTracker: EasyPostTracker,
    ): Boolean {
        // Get carrier from EasyPost if possible
        var shouldUpdateShipment = false
        val shouldLogDebug = shouldLogWebhookDebug()
        val actualCarrier = ShipmentCarrier.fromEasyPostString(easyPostTracker.carrier)
        if (dbShipment == null) {
            logger.warn("No shipment found for tracking info $easyPostTracker")
            return true
        }

        val shipmentUpdateData = ShipmentTrackingUpdate(
            shipmentToken = dbShipment.token,
            provider = dbShipment.provider,
            trackingStatus = dbShipment.trackingStatus,
            failedAt = dbShipment.failedAt,
            returnedAt = dbShipment.returnedAt,
            deliveryEtaAt = dbShipment.deliveryEtaAt,
        )

        val carriersDoNotMatch = (actualCarrier != null && actualCarrier != dbShipment.provider)
        val usesUspsForDhlEcommerce = actualCarrier == ShipmentCarrier.USPS &&
            DhlEcommerceUspsRouting.usesUsps(dbShipment.provider, dbShipment.trackingCode)
        val labelPurchasedByFaire =
            dbShipment.labelPurchasedBy == Shipment.LabelPurchasedBy.FAIRE
        val isInterlinkExpressRetryForDpd = DpdInterlinkExpressRetry.isRetryTrackerForDpdShipment(
            shipmentProvider = dbShipment.provider,
            trackerCarrier = actualCarrier,
        )
        if (carriersDoNotMatch && !labelPurchasedByFaire && !usesUspsForDhlEcommerce && !isInterlinkExpressRetryForDpd) {
            val brandProvidedShippingProviderName = dbShipment.brandProvidedShippingProviderName
            val enableFuzzyBrandProvidedShippingProviderMatch = settings.get(
                dbShipment.token,
                ENABLE_FUZZY_BRAND_PROVIDED_SHIPPING_PROVIDER_MATCH_260731,
            )
            val inferredProviderUpdateDecision = BrandProvidedShippingProviderMatcher.evaluateInferredProviderUpdate(
                enableFuzzyBrandProvidedShippingProviderMatch = enableFuzzyBrandProvidedShippingProviderMatch,
                brandProvidedShippingProviderName = brandProvidedShippingProviderName,
                inferredCarrier = actualCarrier,
            )
            val fuzzyMatchResult = inferredProviderUpdateDecision.fuzzyMatchResult
            if (fuzzyMatchResult != null) {
                EasyPostInferredProviderFuzzyMatchMetric.increment(
                    MATCH_RESULT withValue fuzzyMatchResult,
                )
            }
            if (inferredProviderUpdateDecision.shouldUpdate) {
                logger.info(
                    message = "Updated shipment provider from EasyPost inferred carrier",
                    metadata = mapOf(
                        "shipmentToken" to dbShipment.token,
                        "providerBefore" to dbShipment.provider?.name,
                        "providerAfter" to actualCarrier.name,
                        "brandProvidedShippingProviderName" to brandProvidedShippingProviderName,
                        "enableFuzzyBrandProvidedShippingProviderMatch" to
                            enableFuzzyBrandProvidedShippingProviderMatch,
                    ).filterNotNullValues(),
                )
                shipmentUpdateData.provider = actualCarrier
                shouldUpdateShipment = true
            } else {
                logger.info(
                    message = "Skipping provider update because inferred carrier does not fuzzy-match brand provided name",
                    metadata = mapOf(
                        "shipmentToken" to dbShipment.token,
                        "providerBefore" to dbShipment.provider?.name,
                        "inferredCarrier" to actualCarrier.name,
                        "brandProvidedShippingProviderName" to brandProvidedShippingProviderName,
                        "enableFuzzyBrandProvidedShippingProviderMatch" to
                            enableFuzzyBrandProvidedShippingProviderMatch,
                    ).filterNotNullValues(),
                )
            }
        }

        // Try getting ETA from EasyPost if possible
        val etaAt = easyPostTracker.est_delivery_date?.let { DateTimes.parseRFC3339DateTime(it) }

        // EasyPost sometimes returns an invalid date earlier than the year 2000 instead of null
        val invalidDate = DateTime(2000, 1, 1, 0, 0, 0)
        if (etaAt != null && etaAt.millis != 0L && etaAt > invalidDate && dbShipment.deliveryEtaAt != etaAt) {
            shipmentUpdateData.deliveryEtaAt = etaAt
            shouldUpdateShipment = true
        }
        val uspsStatusAdvancesDhlShipment = usesUspsForDhlEcommerce && advancesShipment(
            status = easyPostTracker.status,
            inTransitAt = dbShipment.inTransitAt,
            deliveredAt = dbShipment.deliveredAt,
        )
        shouldUpdateShipment = shouldUpdateShipment
            || uspsStatusAdvancesDhlShipment
            || haveTrackingDetailsChanged(session, dbShipment, dbShipmentTracker, easyPostTracker)

        if (shouldLogDebug) {
            logger.info(
                message = "Evaluated EasyPost tracker update for shipment",
                metadata = mapOf(
                    "shipmentToken" to dbShipment.token,
                    "easyPostTrackerId" to easyPostTracker.id,
                    "easyPostShipmentId" to easyPostTracker.shipment_id,
                    "easyPostStatus" to easyPostTracker.status?.name,
                    "trackingDetailsCount" to easyPostTracker.tracking_details.size,
                    "currentShipmentProvider" to dbShipment.provider?.name,
                    "currentShipmentTrackingStatus" to dbShipment.trackingStatus?.name,
                    "labelPurchasedByFaire" to labelPurchasedByFaire,
                    "carriersDoNotMatch" to carriersDoNotMatch,
                    "easyPostCarrier" to easyPostTracker.carrier,
                    "providerBefore" to dbShipment.provider?.name,
                    "providerAfter" to shipmentUpdateData.provider?.name,
                    "deliveryEtaBefore" to dbShipment.deliveryEtaAt?.toString(),
                    "deliveryEtaFromEasyPost" to etaAt?.toString(),
                    "deliveryEtaAfter" to shipmentUpdateData.deliveryEtaAt?.toString(),
                    "shouldUpdateShipment" to shouldUpdateShipment,
                ).filterNotNullValues(),
            )
        }

        if (shouldLogDebug) {
            logger.info(
                message = "Skipping ShipmentTrackingUpdateEvent publish for EasyPost tracker update",
                metadata = mapOf(
                    "shipmentToken" to dbShipment.token,
                    "easyPostTrackerId" to easyPostTracker.id,
                    "easyPostShipmentId" to easyPostTracker.shipment_id,
                    "easyPostStatus" to easyPostTracker.status?.name,
                    "trackingDetailsCount" to easyPostTracker.tracking_details.size,
                    "shouldUpdateShipment" to shouldUpdateShipment,
                ).filterNotNullValues(),
            )
        }

        if (shouldUpdateShipment) {
            shipmentUpdateData.easyPostTracker = easyPostTracker

            logger.info(
                message = "Creating or updating DbShipmentTracker for shipment ${dbShipment.token}",
                metadata = mapOf(
                    "shipmentToken" to dbShipment.token,
                    "easyPostTrackerId" to easyPostTracker.id,
                    "easyPostShipmentId" to easyPostTracker.shipment_id,
                    "easyPostStatus" to easyPostTracker.status?.name,
                ).filterNotNullValues(),
            )
            shipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = easyPostTracker.tracking_code,
                carrier = easyPostTracker.toShipmentTrackingCarrier(),
                vendor = EASY_POST,
                vendorTrackerId = easyPostTracker.id,
                vendorShipmentId = easyPostTracker.shipment_id,
                status = easyPostTracker.status?.toTrackingStatus() ?: UNDEFINED,
                shipment = dbShipment,
                trackingUrl = easyPostTracker.public_url,
                shipmentTracker = easyPostTracker.toShipmentTracker(),
                now = clock.currentDateTime(),
            )

            updateDbShipment(shipmentUpdateData)
        }

        eventPublisher.publish(
            ShipmentDutiesDetectedEvent(
                shipmentToken = dbShipment.token,
                easyPostTracker = easyPostTracker,
            ),
        )

        return true
    }

    private fun advancesShipment(status: EasyPostTracker.Status?, inTransitAt: DateTime?, deliveredAt: DateTime?): Boolean {
        return when (status) {
            in_transit, out_for_delivery -> inTransitAt == null
            delivered -> deliveredAt == null
            available_for_pickup,
            cancelled,
            error,
            failure,
            pre_transit,
            return_to_sender,
            unknown,
            null,
            -> false
        }
    }

    private fun haveTrackingDetailsChanged(
        session: ReadSession,
        dbShipment: DbShippingShipment,
        dbShipmentTracker: DbShipmentTracker?,
        easyPostTracker: EasyPostTracker,
    ): Boolean {
        // if shipment does not have a tracker, we should update the shipment
        if (dbShipmentTracker == null) return true

        val now = clock.currentDateTime()
        val trackingDetails = easyPostTracker.tracking_details

        var shouldUpdate = false
        for (detail in trackingDetails) {
            if (detail.status == null || detail.datetime == null) continue
            val statusChanged = dbShipment.trackingStatus == null ||
                dbShipment.trackingStatus!! < detail.status!!.toTrackingStatus()

            shouldUpdate = shouldUpdate || when (detail.status!!) {
                out_for_delivery,
                in_transit,
                -> {
                    val inTransitAt = DateTime.parse(detail.datetime)
                    if (statusChanged) {
                        true
                    } else if (inTransitAt.isAfter(now.plusDays(1))) {
                        // EasyPost bugs return inTransitAt dates way in the future. Allow 1 day for timezone errors.
                        dbShipment.inTransitAt == null || dbShipment.inTransitAt!!.isAfter(now)
                    } else {
                        dbShipment.inTransitAt == null || dbShipment.inTransitAt!!.isAfter(inTransitAt)
                    }
                }
                delivered -> {
                    true
                }
                failure -> {
                    val failedAt = DateTime.parse(detail.datetime)
                    dbShipment.failedAt == null || failedAt.isAfter(dbShipment.failedAt)
                }
                return_to_sender -> {
                    val returnedAt = DateTime.parse(detail.datetime)
                    dbShipment.returnedAt == null || returnedAt.isAfter(dbShipment.returnedAt)
                }
                available_for_pickup,
                pre_transit,
                cancelled,
                unknown,
                error,
                -> {
                    false
                }
            }
        }

        return shouldUpdate
    }

    private fun updateDbShipment(
        shipmentUpdateData: ShipmentTrackingUpdate,
    ) {
        logger.info(
            message = "Applying shipment update using shipmentTrackingUpdate Data",
            metadata = mapOf(
                "shipmentToken" to shipmentUpdateData.shipmentToken,
                "failedAt" to shipmentUpdateData.failedAt?.toString(),
                "returnedAt" to shipmentUpdateData.returnedAt?.toString(),
                "deliveryEtaAt" to shipmentUpdateData.deliveryEtaAt?.toString(),
                "provider" to shipmentUpdateData.provider?.name,
                "easyPostTrackerId" to shipmentUpdateData.easyPostTracker?.id,
                "easyPostShipmentId" to shipmentUpdateData.easyPostTracker?.shipment_id,
                "easyPostStatus" to shipmentUpdateData.easyPostTracker?.status?.name,
                "trackingDetailsCount" to shipmentUpdateData.easyPostTracker?.tracking_details?.size,
            ).filterNotNullValues(),
        )

        eventPublisher.publish(
            ShipmentTrackingUpdateEvent(
                shipmentToken = shipmentUpdateData.shipmentToken,
                shipmentTrackingVendor = EASY_POST,
                provider = shipmentUpdateData.provider,
                deliveryEtaAt = shipmentUpdateData.deliveryEtaAt,
                easyPostTracker = shipmentUpdateData.easyPostTracker,
            ),
        )
    }

    private fun shouldLogWebhookDebug(): Boolean {
        return env.isStagingOrPrereleaseOrTest
    }
}
