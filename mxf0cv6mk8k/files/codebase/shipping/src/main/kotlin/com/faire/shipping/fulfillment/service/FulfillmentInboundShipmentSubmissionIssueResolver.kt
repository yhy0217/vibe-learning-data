package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentSubmissionIssueResolver {
    fun toRejectionCodes(status: Status, submissionError: SubmissionError?): List<FulfillmentInboundShipmentRejectionCode> {
        if (status != Status.FAILED) {
            return listOf()
        }
        return submissionError?.issues.orEmpty()
            .asSequence()
            .map { it.code ?: FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION }
            .distinct()
            .toList()
            .ifEmpty { listOf(FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION) }
    }
}
