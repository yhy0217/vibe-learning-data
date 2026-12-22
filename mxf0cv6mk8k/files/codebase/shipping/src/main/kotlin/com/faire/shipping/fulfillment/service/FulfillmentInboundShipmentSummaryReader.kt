package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.proto.GetInboundShipmentSummaryRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentSummaryReader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    /** Returns no shipments if no statuses specified. */
    fun read(brandToken: Token<BRAND>, statuses: Collection<Status>): GetInboundShipmentSummaryRpcResponse {
        if (statuses.isEmpty()) return GetInboundShipmentSummaryRpcResponse(inboundShipmentCount = 0)

        val (count, earliestExpectedArrivalDate, latestExpectedArrivalDate) =
            transactor.callReplicaReadOnly { session ->
                FulfillmentInboundShipmentQueries.findCountAndExpectedArrivalDateRangeForBrandByStatuses(
                    session = session,
                    brandToken = brandToken,
                    statuses = statuses,
                )
            }
        return GetInboundShipmentSummaryRpcResponse(
            inboundShipmentCount = count.toInt(),
            earliestExpectedArrivalDate = earliestExpectedArrivalDate?.toString(),
            latestExpectedArrivalDate = latestExpectedArrivalDate?.toString(),
        )
    }
}
