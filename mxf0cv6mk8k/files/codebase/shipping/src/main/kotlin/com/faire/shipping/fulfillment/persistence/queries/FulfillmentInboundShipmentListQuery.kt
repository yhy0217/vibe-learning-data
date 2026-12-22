package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.proto.shipping.InboundShipmentStatus.Status
import org.joda.time.DateTime

data class FulfillmentInboundShipmentListFilter(
    val brandToken: Token<BRAND>,
    val statuses: Set<Status>?,
    val createdAtOrAfter: DateTime?,
    val createdBefore: DateTime?,
    val search: FulfillmentInboundShipmentSearchTerms?,
)

data class FulfillmentInboundShipmentSearchTerms(
    val vendorId: String?,
    val inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>?,
)

data class FulfillmentInboundShipmentListSort(
    val column: Column,
    val descending: Boolean,
) {
    enum class Column {
        CREATED_AT,
        EXPECTED_ARRIVAL_DATE,
    }
}
