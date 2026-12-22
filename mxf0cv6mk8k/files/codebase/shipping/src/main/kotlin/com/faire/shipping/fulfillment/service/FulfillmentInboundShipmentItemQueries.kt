package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItemTable
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

object FulfillmentInboundShipmentItemQueries :
    EntityWithTokenQueries<DbFulfillmentInboundShipmentItem, FULFILLMENT_INBOUND_SHIPMENT_ITEM>(
        DbFulfillmentInboundShipmentItem::class.java,
    ) {
    fun findByInboundShipmentContainerToken(
        session: ReadSession,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        maxResults: Int,
    ): List<DbFulfillmentInboundShipmentItem> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addEq(items.inboundShipmentContainerToken, inboundShipmentContainerToken)
            addIsNull(items.deletedAt)
        }.maxResults(maxResults).list()
    }

    fun findDeletedByInboundShipmentContainerTokenAndVendorInventoryIds(
        session: ReadSession,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        vendorInventoryIds: Collection<String>,
    ): List<DbFulfillmentInboundShipmentItem> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addEq(items.inboundShipmentContainerToken, inboundShipmentContainerToken)
            addIsNotNull(items.deletedAt)
            addIn(items.vendorInventoryId, vendorInventoryIds)
        }.list()
    }

    fun findByInboundShipmentContainerTokens(
        session: ReadSession,
        inboundShipmentContainerTokens: Collection<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
    ): List<DbFulfillmentInboundShipmentItem> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addIn(items.inboundShipmentContainerToken, inboundShipmentContainerTokens)
            addIsNull(items.deletedAt)
        }.list()
    }

    fun findByInboundShipmentToken(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        includeDeleted: Boolean = false,
    ): List<DbFulfillmentInboundShipmentItem> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addEq(items.inboundShipmentToken, inboundShipmentToken)
            if (!includeDeleted) {
                addIsNull(items.deletedAt)
            }
        }.list()
    }

    internal fun findPageByInboundShipmentToken(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        afterToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>?,
        maxResults: Int,
    ): List<DbFulfillmentInboundShipmentItem> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addEq(items.inboundShipmentToken, inboundShipmentToken)
            addIsNull(items.deletedAt)
            if (afterToken != null) {
                addGt(items.token, afterToken)
            }
            orderAsc(items.token)
        }.maxResults(maxResults).list()
    }

    fun sumQuantitiesByInboundShipmentTokens(
        session: ReadSession,
        inboundShipmentTokens: Set<Token<FULFILLMENT_INBOUND_SHIPMENT>>,
    ): Map<Token<FULFILLMENT_INBOUND_SHIPMENT>, FulfillmentInboundShipmentQuantityTotals> {
        if (inboundShipmentTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addIn(items.inboundShipmentToken, inboundShipmentTokens)
            addIsNull(items.deletedAt)
            project(
                YawnProjections.triple(
                    YawnProjections.groupBy(items.inboundShipmentToken),
                    YawnProjections.sum(items.expectedQuantity),
                    YawnProjections.sum(items.stowedQuantity),
                ),
            )
        }.list().associate { (inboundShipmentToken, expected, stowed) ->
            inboundShipmentToken to FulfillmentInboundShipmentQuantityTotals(expected = expected, stowed = stowed)
        }
    }

    internal fun sumSkuQuantitiesByInboundShipmentTokens(
        session: ReadSession,
        inboundShipmentTokens: Set<Token<FULFILLMENT_INBOUND_SHIPMENT>>,
    ): Map<Token<FULFILLMENT_INBOUND_SHIPMENT>, List<FulfillmentInboundShipmentItemQuantities>> {
        if (inboundShipmentTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbFulfillmentInboundShipmentItemTable) { items ->
            addIn(items.inboundShipmentToken, inboundShipmentTokens)
            addIsNull(items.deletedAt)
            project(
                FulfillmentInboundShipmentSkuQuantityTotalsProjection.create(
                    inboundShipmentToken = YawnProjections.groupBy(items.inboundShipmentToken),
                    vendorInventoryId = YawnProjections.groupBy(items.vendorInventoryId),
                    expected = YawnProjections.sum(items.expectedQuantity),
                    stowed = YawnProjections.sum(items.stowedQuantity),
                ),
            )
        }.list().groupBy(
            keySelector = { it.inboundShipmentToken },
            valueTransform = { skuTotals ->
                FulfillmentInboundShipmentItemQuantities(
                    expectedQuantity = skuTotals.expected.toInt(),
                    stowedQuantity = skuTotals.stowed?.toInt() ?: 0,
                )
            },
        )
    }
}

@YawnProjection
internal data class FulfillmentInboundShipmentSkuQuantityTotals(
    val inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    val vendorInventoryId: String?,
    val expected: Long,
    val stowed: Long?,
)

data class FulfillmentInboundShipmentQuantityTotals(
    val expected: Long,
    val stowed: Long?,
)
