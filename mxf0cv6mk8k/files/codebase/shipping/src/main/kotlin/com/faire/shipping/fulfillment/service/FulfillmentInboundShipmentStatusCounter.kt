package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.GetInboundShipmentStatusCountsResponse
import com.faire.proto.shipping.InboundShipmentStatus
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val KNOWN_STATUSES: List<InboundShipmentStatus.Status> =
    InboundShipmentStatus.Status.entries - InboundShipmentStatus.Status.STATUS_UNKNOWN

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentStatusCounter @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun count(brandToken: Token<BRAND>): GetInboundShipmentStatusCountsResponse {
        val countsByStatus = transactor.callReplicaReadOnly { session ->
            FulfillmentInboundShipmentQueries.countByStatusForBrand(session = session, brandToken = brandToken)
        }
        return GetInboundShipmentStatusCountsResponse(
            statusCounts = KNOWN_STATUSES.map { status ->
                GetInboundShipmentStatusCountsResponse.StatusCount(
                    status = status,
                    count = countsByStatus[status] ?: 0L,
                )
            },
        )
    }
}
