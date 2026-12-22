package com.faire.shipping.fulfillment.service

import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode

sealed class FulfillmentVendorClientException : RuntimeException() {
    data class ProductAlreadyExists(val existingSkus: List<String>) : FulfillmentVendorClientException()
    data class VariantHasInventory(override val message: String) : FulfillmentVendorClientException()
    data class DuplicateVariantNames(override val message: String) : FulfillmentVendorClientException()
    data class Unknown(override val message: String) : FulfillmentVendorClientException()
    class RateLimited : FulfillmentVendorClientException()
    data class TemporarilyUnavailable(override val message: String) : FulfillmentVendorClientException()
    class ReceivingLabelsNotReady : FulfillmentVendorClientException()
    data class InboundShipmentRejected(
        val rejectionCodes: List<FulfillmentInboundShipmentRejectionCode>,
        override val message: String,
    ) : FulfillmentVendorClientException()
    data class InboundShipmentTrackingRejected(
        val trackingIssue: FulfillmentInboundShipmentTrackingIssue?,
        override val message: String,
    ) : FulfillmentVendorClientException()
    data class InboundShipmentCancelRejected(
        val cancelIssue: FulfillmentInboundShipmentCancelIssue?,
        override val message: String,
    ) : FulfillmentVendorClientException()
}
