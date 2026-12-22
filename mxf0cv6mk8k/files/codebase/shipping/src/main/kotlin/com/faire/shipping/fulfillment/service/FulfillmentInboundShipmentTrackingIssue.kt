package com.faire.shipping.fulfillment.service

enum class FulfillmentInboundShipmentTrackingIssue(
    val localizationKey: String,
) {
    SUBMISSION_IN_PROGRESS("inbound_shipment.tracking_issue.submission_in_progress"),
    NOT_EDITABLE("inbound_shipment.tracking_issue.not_editable"),
    SHIPPING_LABELS_PURCHASED("inbound_shipment.tracking_issue.shipping_labels_purchased"),
    DUPLICATE_TRACKING_NUMBER("inbound_shipment.tracking_issue.duplicate_tracking_number"),
    UPDATE_FAILED("inbound_shipment.tracking_issue.update_failed"),
}
