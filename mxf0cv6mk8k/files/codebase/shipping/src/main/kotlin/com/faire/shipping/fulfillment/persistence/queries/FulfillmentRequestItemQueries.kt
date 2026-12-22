package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_REQUEST_ITEM
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItemTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipmentTable
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

/**
 * The quantity of regular items for one vendor match on one pushed request that has no linked shipment yet.
 */
data class PushedUnshippedItemQuantity(
    val requestToken: Token<FULFILLMENT_REQUEST>,
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val quantity: Long,
)

object FulfillmentRequestItemQueries :
    EntityWithTokenQueries<DbFulfillmentRequestItem, FULFILLMENT_REQUEST_ITEM>(DbFulfillmentRequestItem::class.java) {

    /**
     * Sums the quantity of regular items on pushed requests with no linked shipment, per request and vendor match.
     * Rows stay per request because callers filter out finished brand orders before summing across requests.
     * Items created before [createdAtOrAfter] are skipped so the scan stays bounded.
     */
    fun sumPushedUnshippedQuantitiesByRequest(
        session: ReadSession,
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
        createdAtOrAfter: DateTime,
    ): List<PushedUnshippedItemQuantity> {
        return session.createYawnProjectedCriteria(DbFulfillmentRequestItemTable) { item ->
            addIn(item.fulfillmentProductVendorMatchToken, vendorMatchTokens)
            addEq(item.itemType, FulfillmentRequestItemType.REGULAR)
            addGe(item.createdAt, createdAtOrAfter)
            addExists(DbFulfillmentRequestTable.forSubQuery()) { request ->
                addEq(request.token, item.fulfillmentRequestToken)
                addEq(request.pushStatus, PushStatus.PUSHED)
            }
            addNotExists(DbFulfillmentShipmentTable.forSubQuery()) { shipment ->
                addEq(shipment.fulfillmentRequestToken, item.fulfillmentRequestToken)
                addIsNotNull(shipment.shipmentToken)
            }
            project(
                YawnProjections.triple(
                    YawnProjections.groupBy(item.fulfillmentRequestToken),
                    YawnProjections.groupBy(item.fulfillmentProductVendorMatchToken),
                    YawnProjections.sum(item.fulfillmentQuantity),
                ),
            )
        }.list().map { (requestToken, vendorMatchToken, quantity) ->
            PushedUnshippedItemQuantity(requestToken, vendorMatchToken, quantity)
        }
    }
}
