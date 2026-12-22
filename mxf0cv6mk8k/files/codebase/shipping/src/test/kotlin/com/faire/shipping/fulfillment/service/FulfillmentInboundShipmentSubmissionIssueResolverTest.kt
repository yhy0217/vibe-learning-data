package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmissionIssueResolverTest {
    @Test
    fun `a failed shipment returns every stored rejection code once`() {
        val submissionError = submissionError(
            FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
            FulfillmentInboundShipmentRejectionCode.REFERENCE_ALREADY_USED,
            FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
        )

        assertThat(FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(Status.FAILED, submissionError))
            .containsExactly(
                FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
                FulfillmentInboundShipmentRejectionCode.REFERENCE_ALREADY_USED,
            )
    }

    @Test
    fun `a stored code that no longer exists next to a known one becomes an unrecognized rejection`() {
        val submissionError = submissionError(FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED, null)

        assertThat(FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(Status.FAILED, submissionError))
            .containsExactly(
                FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
                FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION,
            )
    }

    @Test
    fun `a failed shipment with no stored issues returns an unrecognized rejection`() {
        val unrecognized = listOf(FulfillmentInboundShipmentRejectionCode.UNRECOGNIZED_REJECTION)

        assertThat(FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(Status.FAILED, null))
            .isEqualTo(unrecognized)
        assertThat(FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(Status.FAILED, SubmissionError()))
            .isEqualTo(unrecognized)
    }

    @Test
    fun `a shipment that is not failed returns no codes even with an old error stored`() {
        val submissionError = submissionError(FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED)

        assertThat(FulfillmentInboundShipmentSubmissionIssueResolver.toRejectionCodes(Status.DRAFT, submissionError))
            .isEmpty()
    }

    private fun submissionError(vararg codes: FulfillmentInboundShipmentRejectionCode?): SubmissionError =
        SubmissionError(issues = codes.map { SubmissionError.Issue(code = it) })
}
