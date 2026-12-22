package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SUBMITTED_OR_LATER_STATUSES: List<Status> = Status.entries.filter { it.isSubmittedOrLater }

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSubmissionChecker @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun hasSubmittedInboundShipment(brandToken: Token<BRAND>): Boolean =
        transactor.callReplicaReadOnly { session ->
            FulfillmentInboundShipmentQueries.existsForBrandByCreatedViaAndStatuses(
                session = session,
                brandToken = brandToken,
                createdVia = CreatedVia.BRAND_PORTAL,
                statuses = SUBMITTED_OR_LATER_STATUSES,
            )
        }
}

private val Status.isSubmittedOrLater: Boolean
    get() = when (this) {
        Status.SUBMITTED,
        Status.AWAITING,
        Status.ARRIVED,
        Status.RECEIVING,
        Status.COMPLETED_WITHOUT_DISCREPANCIES,
        Status.COMPLETED_WITH_DISCREPANCIES,
        -> true
        Status.STATUS_UNKNOWN,
        Status.DRAFT,
        Status.FAILED,
        Status.CANCELLED,
        -> false
    }
