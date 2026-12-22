package com.faire.vendor.sapient.api

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.proto.sapient.SapientCreateTrackerRequestEntry
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.google.gson.Gson
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.SAPIENT)

/**
 * Real implementation of the SapientClient interface.
 */
internal class RealSapientClient @Inject internal constructor(
    private val sapientServiceApi: SapientServiceApi,
    private val gson: Gson,
) : SapientClient {
    override fun createTracker(trackingCode: String): ShipmentTracker? {
        val createTrackerRequest = listOf(
            SapientCreateTrackerRequestEntry(
                trackingNumber = trackingCode,
                carrierCode = SapientClient.ROYALMAIL_CARRIER_CODE,
            ),
        )

        val createTrackerResponse = sapientServiceApi.createTracker(createTrackerRequest).safeExecute(false)
        val formattedResponseBody = gson.toJson(createTrackerResponse.response?.body())

        // Sapient always returns a response if the request is successful, we know it fails if the result is null or empty
        if (!createTrackerResponse.isSuccess()
            || createTrackerResponse.success == null
            || createTrackerResponse.success!!.isEmpty()
        ) {
            logger.warn(
                "Sapient createTracker failed on "
                    + "${createTrackerResponse.failure} for tracking code $trackingCode: $formattedResponseBody",
            )

            return null
        }

        logger.info("Sapient createTracker response: $formattedResponseBody")

        return createTrackerResponse.success!!.single().toShipmentTracker()
    }
}
