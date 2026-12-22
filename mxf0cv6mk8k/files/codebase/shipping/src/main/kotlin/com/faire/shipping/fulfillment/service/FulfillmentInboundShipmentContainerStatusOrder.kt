package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentContainerStatusOrder {
    fun canApplyVendorStatus(storedStatus: Status, vendorStatus: Status): Boolean =
        vendorStatus != Status.STATUS_UNKNOWN &&
            (storedStatus == vendorStatus || rank(vendorStatus) > rank(storedStatus))

    private fun rank(status: Status): Int = when (status) {
        Status.STATUS_UNKNOWN -> 0
        Status.AWAITING -> 1
        Status.ARRIVED -> 2
        Status.RECEIVING -> 3
        Status.STOWED, Status.CANCELLED -> 4
    }
}
