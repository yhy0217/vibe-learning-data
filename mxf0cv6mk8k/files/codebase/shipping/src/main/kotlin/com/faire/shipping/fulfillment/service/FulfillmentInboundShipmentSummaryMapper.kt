package com.faire.shipping.fulfillment.service

import com.faire.persistence.ReadSession
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.InboundShipmentSubmissionIssue
import com.faire.proto.shipping.InboundShipmentSummary
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment

internal object FulfillmentInboundShipmentSummaryMapper {
    fun toSummary(
        session: ReadSession,
        dbInboundShipment: DbFulfillmentInboundShipment,
        quantityTotals: FulfillmentInboundShipmentQuantityTotals?,
        skuQuantities: List<FulfillmentInboundShipmentItemQuantities>,
    ): InboundShipmentSummary = InboundShipmentSummary(
        token = dbInboundShipment.token.id,
        externalId = dbInboundShipment.vendorId,
        purchaseOrderNumber = dbInboundShipment.purchaseOrderNumber,
        status = dbInboundShipment.status,
        createdAt = dbInboundShipment.createdAt.millis,
        submittedAt = dbInboundShipment.submittedAt?.millis,
        expectedArrivalDate = dbInboundShipment.expectedArrivalDate?.toString(),
        quantityTotals = InboundShipmentSummary.QuantityTotals(
            expected = quantityTotals?.expected ?: 0L,
            stowed = quantityTotals?.stowed,
        ),
        createdVia = dbInboundShipment.createdVia,
        mismatchedSkuCount = if (dbInboundShipment.status == Status.COMPLETED_WITH_DISCREPANCIES) {
            FulfillmentInboundShipmentDiscrepancyResolver.countMismatchedSkus(skuQuantities).toLong()
        } else {
            null
        },
        lastSubmissionIssues = FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(
            status = dbInboundShipment.status,
            submissionError = dbInboundShipment.lastSubmissionError,
        ).map { rejectionCode -> InboundShipmentSubmissionIssue(issueCode = rejectionCode.issueCode) },
    )
}
