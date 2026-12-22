package com.faire.shipping.fulfillment.task

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.service.FulfillmentCenterCreator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobKnownReceivingFulfillmentCenters
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SeedShipbobReceivingFulfillmentCentersTask @Inject internal constructor(
    private val fulfillmentCenterCreator: FulfillmentCenterCreator,
) : Task {
    override fun doWork() {
        for (vendorFulfillmentCenter in ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS) {
            fulfillmentCenterCreator.createIfAbsent(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                vendorFulfillmentCenter = vendorFulfillmentCenter,
            )
        }
    }
}
