package com.faire.fulfillment.staging_simulation

import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.pagination.toPaginationData
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListFilter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQueries
import com.faire.shipping.fulfillment.service.shipbob.toInboundShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.SimulatedInboundShipmentItem
import com.faire.shipping.proto.SimulatedInboundShipmentItemsResponse
import com.faire.shipping.proto.SimulatedInboundShipmentStatus
import com.faire.shipping.proto.SimulatedInboundShipmentsResponse
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus
import com.faire.yawn.pagination.Page
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ITEM_PAGE_SIZE = 100
private val SIMULATABLE_STATUSES = ShipbobReceivingStatus.entries - ShipbobReceivingStatus.CANCELLED

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SimulateInboundShipmentService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun list(
        filter: FulfillmentInboundShipmentListFilter,
        sort: FulfillmentInboundShipmentListSort,
        page: Page,
    ): SimulatedInboundShipmentsResponse {
        return transactor.callReplicaReadOnly { session ->
            val result = FulfillmentInboundShipmentQueries.findByBrand(session, filter, sort, page)
            SimulatedInboundShipmentsResponse(
                inboundShipments = result.results.map { toStatus(session, it) },
                availableVendorStatuses = SIMULATABLE_STATUSES.map { it.vendorValue },
                paginationData = result.toPaginationData(),
            )
        }
    }

    fun items(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        afterItemToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>?,
    ): SimulatedInboundShipmentItemsResponse {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrand(session, inboundShipmentToken, brandToken)
                ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
            val items = FulfillmentInboundShipmentItemQueries.findPageByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                afterToken = afterItemToken,
                maxResults = ITEM_PAGE_SIZE + 1,
            )
            SimulatedInboundShipmentItemsResponse(
                items = items.take(ITEM_PAGE_SIZE).map { item ->
                    SimulatedInboundShipmentItem(
                        inboundShipmentItemToken = item.token.id,
                        expectedQuantity = item.expectedQuantity,
                        receivedQuantity = item.receivedQuantity,
                        stowedQuantity = item.stowedQuantity,
                        vendorSku = item.vendorSku,
                    )
                },
                nextItemToken = if (items.size > ITEM_PAGE_SIZE) items[ITEM_PAGE_SIZE - 1].token.id else null,
            )
        }
    }

    fun simulate(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorStatus: ShipbobReceivingStatus,
        itemQuantities: Map<Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>, Int>,
    ): SimulatedInboundShipmentStatus {
        requireRequest(vendorStatus in SIMULATABLE_STATUSES) { "ShipBob cancellations cannot be simulated" }
        return transactor.callPrimary { session ->
            val dbShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrandForUpdate(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                brandToken = brandToken,
            )?.takeIf { it.deletedAt == null }
                ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
            dbShipment.simulationBlockReason()?.let { throw ApiException.conflict(it) }

            if (itemQuantities.isNotEmpty()) {
                val items = FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(session, inboundShipmentToken)
                requireRequest(items.mapToSet { it.token }.containsAll(itemQuantities.keys)) {
                    "All items must belong to the selected shipment and be active"
                }
                val totalStowed = items.sumOf { (itemQuantities[it.token] ?: it.stowedQuantity ?: 0).toLong() }
                val totalReceived = items.sumOf { (itemQuantities[it.token] ?: it.receivedQuantity ?: 0).toLong() }
                requireRequest(totalStowed <= Int.MAX_VALUE && totalReceived <= Int.MAX_VALUE) {
                    "Shipment quantities must not exceed ${Int.MAX_VALUE} units"
                }
                for (item in items) {
                    val quantity = itemQuantities[item.token] ?: continue
                    item.setVendorFields(
                        expectedQuantity = item.expectedQuantity,
                        receivedQuantity = quantity,
                        stowedQuantity = quantity,
                        vendorSku = item.vendorSku,
                        vendorProductName = item.vendorProductName,
                        lotExpirationDate = item.lotExpirationDate,
                    )
                    session.update(item)
                }
                session.flush()
            }
            val quantities = if (vendorStatus == ShipbobReceivingStatus.COMPLETED) {
                FulfillmentInboundShipmentItemQueries.sumSkuQuantitiesByInboundShipmentTokens(
                    session = session,
                    inboundShipmentTokens = setOf(inboundShipmentToken),
                )[inboundShipmentToken].orEmpty()
            } else {
                listOf()
            }
            dbShipment.setReceivingStatus(vendorStatus.toInboundShipmentStatus(quantities), vendorStatus.vendorValue)
            session.update(dbShipment)
            toStatus(session, dbShipment)
        }
    }

    private fun toStatus(
        session: ReadSession,
        dbShipment: DbFulfillmentInboundShipment,
    ): SimulatedInboundShipmentStatus {
        return SimulatedInboundShipmentStatus(
            inboundShipmentToken = dbShipment.token.id,
            externalId = dbShipment.vendorId,
            vendorStatus = dbShipment.vendorStatus,
            status = dbShipment.status,
            canSimulate = dbShipment.simulationBlockReason() == null,
            expectedArrivalDate = dbShipment.expectedArrivalDate?.toString(),
        )
    }
}

private fun DbFulfillmentInboundShipment.simulationBlockReason(): String? = when {
    status == Status.SUBMITTED -> "Inbound shipment submission is still in progress"
    status == Status.CANCELLED -> "Cancelled inbound shipments cannot be changed"
    fulfillmentVendor != FulfillmentVendor.SHIPBOB || vendorId.isNullOrBlank() || isEditable ->
        "The shipment must have a ShipBob receiving order"
    else -> null
}
