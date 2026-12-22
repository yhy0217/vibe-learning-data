package com.faire.shipping.fulfillment.service

enum class FulfillmentInboundShipmentCancelIssue(
    val localizationKey: String,
) {
    NO_LONGER_CANCELLABLE("inbound_shipment.cancel_issue.no_longer_cancellable"),
    CONTACT_SUPPORT("inbound_shipment.cancel_issue.contact_support"),
    SUBMISSION_IN_PROGRESS("inbound_shipment.cancel_issue.submission_in_progress"),
    SHIPPING_LABELS_PURCHASED("inbound_shipment.cancel_issue.shipping_labels_purchased"),
    LINKED_TO_RECEIVING_ORDER("inbound_shipment.cancel_issue.linked_to_receiving_order"),
}
