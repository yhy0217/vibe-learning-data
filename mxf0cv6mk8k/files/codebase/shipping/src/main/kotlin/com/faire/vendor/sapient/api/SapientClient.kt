package com.faire.vendor.sapient.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentTracker

/**
 * Interface for the Intersoft SAPIENT HTTP client.
 */
@TagProductArea(ProductArea.SAPIENT)
internal interface SapientClient {
    /**
     * Register the supplied tracking numbers and carrier code so that tracking events will be monitored
     * and pushed to the Sapient tracking webhook
     */
    fun createTracker(trackingCode: String): ShipmentTracker?

    companion object {
        const val ROYALMAIL_CARRIER_CODE = "RM"
    }
}
