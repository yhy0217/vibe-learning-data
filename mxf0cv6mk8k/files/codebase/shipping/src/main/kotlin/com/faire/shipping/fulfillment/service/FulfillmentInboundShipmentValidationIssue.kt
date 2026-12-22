package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.shipping.InboundShipmentSubmissionIssue

internal data class FulfillmentInboundShipmentValidationIssue(
    val code: Code,
    val containerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    val productOptionToken: Token<PRODUCT_OPTION>,
) {
    enum class Code(val issueCode: InboundShipmentSubmissionIssue.IssueCode) {
        MISSING_BARCODE(InboundShipmentSubmissionIssue.IssueCode.MISSING_BARCODE),
        PRODUCT_NOT_SYNCED(InboundShipmentSubmissionIssue.IssueCode.PRODUCT_NOT_SYNCED),
    }
}
