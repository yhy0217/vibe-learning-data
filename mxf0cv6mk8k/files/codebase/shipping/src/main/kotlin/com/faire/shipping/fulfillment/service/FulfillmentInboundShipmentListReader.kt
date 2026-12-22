package com.faire.shipping.fulfillment.service

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.pagination.toPaginationData
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.ListInboundShipmentsResponse
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListFilter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.yawn.pagination.Page
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentListReader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun list(
        filter: FulfillmentInboundShipmentListFilter,
        sort: FulfillmentInboundShipmentListSort,
        page: Page,
    ): ListInboundShipmentsResponse {
        return transactor.callReplicaReadOnly { session ->
            val result = FulfillmentInboundShipmentQueries.findByBrand(
                session = session,
                filter = filter,
                sort = sort,
                page = page,
            )
            val quantityTotals = FulfillmentInboundShipmentItemQueries.sumQuantitiesByInboundShipmentTokens(
                session = session,
                inboundShipmentTokens = result.results.mapToSet { it.token },
            )
            val skuQuantities = FulfillmentInboundShipmentItemQueries.sumSkuQuantitiesByInboundShipmentTokens(
                session = session,
                inboundShipmentTokens = result.results
                    .filter { it.status == Status.COMPLETED_WITH_DISCREPANCIES }
                    .mapToSet { it.token },
            )
            ListInboundShipmentsResponse(
                inboundShipments = result.results.map { dbInboundShipment ->
                    FulfillmentInboundShipmentSummaryMapper.toSummary(
                        session = session,
                        dbInboundShipment = dbInboundShipment,
                        quantityTotals = quantityTotals[dbInboundShipment.token],
                        skuQuantities = skuQuantities[dbInboundShipment.token].orEmpty(),
                    )
                },
                paginationData = result.toPaginationData(),
            )
        }
    }
}
