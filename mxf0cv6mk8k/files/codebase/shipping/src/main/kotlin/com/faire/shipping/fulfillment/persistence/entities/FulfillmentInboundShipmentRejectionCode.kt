package com.faire.shipping.fulfillment.persistence.entities

import com.faire.proto.shipping.InboundShipmentSubmissionIssue

enum class FulfillmentInboundShipmentRejectionCode(val issueCode: InboundShipmentSubmissionIssue.IssueCode) {
    ARRIVAL_DATE_REJECTED(InboundShipmentSubmissionIssue.IssueCode.ARRIVAL_DATE_REJECTED),
    REFERENCE_INVALID(InboundShipmentSubmissionIssue.IssueCode.REFERENCE_INVALID),
    REFERENCE_ALREADY_USED(InboundShipmentSubmissionIssue.IssueCode.REFERENCE_ALREADY_USED),
    PRODUCTS_NOT_SYNCED(InboundShipmentSubmissionIssue.IssueCode.PRODUCTS_NOT_SYNCED),
    LOT_TRACKED_PRODUCT(InboundShipmentSubmissionIssue.IssueCode.LOT_TRACKED_PRODUCT),
    UNRECOGNIZED_REJECTION(InboundShipmentSubmissionIssue.IssueCode.UNRECOGNIZED_REJECTION),
}
