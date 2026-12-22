package com.faire.vendor.sapient.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.ShipmentTrackerWriter
import com.faire.shipments.shipment_tracking.ShipmentTrackingService
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.vendor.sapient.api.SapientClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SAPIENT)

/**
 * Fake Royalmail tracking code provided by Intersoft Sapient.
 * https://api.intersoftsapient.net/docs/v4/api/index.html#tag/Trackings/paths/~1v4~1trackings/post
 */
private val SAPIENT_TEST_TRACKERS = setOf(
    "TT000000005GB",
    "TT000000014GB",
    "TT000000028GB",
    "TT12345678901GB",
)

private val NON_ALPHA_NUMERIC_REGEX = "[\\W_]+".toRegex()

/**
 * SapientShipmentTrackingService is a tracking service that provides shipment tracking for shipments.
 * Currently, it only supports Royal Mail shipments.
 */
@Singleton
internal class SapientShipmentTrackingService @Inject constructor(
    private val sapientClient: SapientClient,
    private val shipmentTrackerWriter: ShipmentTrackerWriter,
    private val env: Env,
    private val settings: Settings,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : ShipmentTrackingService {
    override fun getTracker(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker? {
        // Sapient does not provide a way to get a tracker and tracker created by Sapient does not have a vendorTrackerId.
        return null
    }

    override fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        shipmentToken: String?,
    ): ShipmentTracker? {
        if (carrier != ShipmentCarrier.ROYAL_MAIL) {
            return null
        }

        val shipmentTracker = sapientClient.createTracker(trackingCode)
        shipmentTrackerWriter.saveTracker(shipmentTracker, trackingCode, shipmentToken)

        return shipmentTracker
    }

    override fun getOrCreateTracker(
        shipmentTrackingData: ShipmentTrackingData,
    ): ShipmentTracker? {
        if (shipmentTrackingData.trackingCode.isNullOrEmpty()) {
            logger.info("No tracking available for shipment ${shipmentTrackingData.shipmentToken}")
            return null
        }

        val carrier = ShipmentCarrier.fromClientString(shipmentTrackingData.carrier)
        val trackingCodeToAttempt = getValidatedTrackingCode(shipmentTrackingData.trackingCode!!, carrier)

        if (trackingCodeToAttempt == null) {
            logger.warn("Unable to get any tracker for shipment ${shipmentTrackingData.shipmentToken}")
            return null
        }

        // If we have a vendorShipmentId, it means we already have a Sapient tracker for this shipment.
        if (shipmentTrackingData.vendorShipmentId != null && shipmentTrackingData.shipmentToken != null) {
            return getExistingTracker(shipmentTrackingData.shipmentToken!!.toToken(), shipmentTrackingData.vendorShipmentId!!)
        }

        logger.info(
            "Attempting to create tracker with $carrier for ${shipmentTrackingData.shipmentToken}"
                + " with trackingCode ${shipmentTrackingData.trackingCode}",
        )

        val shipmentTracker = createTracker(
            trackingCode = trackingCodeToAttempt,
            carrier = carrier,
            shipmentToken = shipmentTrackingData.shipmentToken,
        )

        if (shipmentTracker == null) {
            logger.info("Attempting carrier $carrier for trackingCode ${shipmentTrackingData.trackingCode} failed")
            logger.warn("Unable to get any tracker for shipment ${shipmentTrackingData.shipmentToken}")

            return null
        }

        logger.info("Attempting carrier $carrier for trackingCode ${shipmentTrackingData.trackingCode} succeeded")

        return shipmentTracker
    }

    override fun getValidatedTrackingCode(trackingCode: String, carrier: ShipmentCarrier?): String? {
        if (env.isStagingOrPrerelease) {
            return if (isTestTrackingCode(trackingCode)
                && settings.get(ShippingShipmentSetting.CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES)
            ) {
                trackingCode
            } else {
                null
            }
        }

        // Remove all non-alphanumeric characters including white spaces and underscore from the tracking code.
        val formattedTrackingCode = trackingCode.trim().replace(NON_ALPHA_NUMERIC_REGEX, "")
        if (formattedTrackingCode != trackingCode) {
            logger.info("Formatted tracking code $formattedTrackingCode from $trackingCode for Sapient tracker creation")
        }

        return formattedTrackingCode
    }

    override fun testTrackingCodes(trackingCodes: List<String>): List<String> {
        return trackingCodes.filter { trackingCode -> isTestTrackingCode(trackingCode) }
    }

    private fun isTestTrackingCode(trackingCode: String): Boolean {
        return trackingCode in SAPIENT_TEST_TRACKERS
    }

    private fun getExistingTracker(shipmentToken: Token<SHIPMENT>, vendorShipmentId: String): ShipmentTracker? {
        return transactor.callReplicaReadOnly { session ->
            val shipmentTrackers = ShipmentTrackerQueries.findByVendorShipmentId(session, vendorShipmentId)
            val existingTracker = shipmentTrackers.firstOrNull { it.shipment.token == shipmentToken }
                ?: return@callReplicaReadOnly null

            wireAdapter.toWire(existingTracker)
        }
    }
}
