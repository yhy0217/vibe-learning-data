package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipmentTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipmentTableDef
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.criteria.query.EntityYawnQueryScope
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

object FulfillmentShipmentQueries :
    EntityWithTokenQueries<DbFulfillmentShipment, FULFILLMENT_SHIPMENT>(DbFulfillmentShipment::class.java) {

    fun findByFulfillmentRequestToken(
        session: ReadSession,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): List<DbFulfillmentShipment> {
        return session.createYawnCriteria(DbFulfillmentShipmentTable) { fulfillmentShipment ->
            addEq(fulfillmentShipment.fulfillmentRequestToken, fulfillmentRequestToken)
        }.list()
    }

    fun findLinkedByFulfillmentRequestToken(
        session: ReadSession,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): List<DbFulfillmentShipment> {
        return session.createYawnCriteria(DbFulfillmentShipmentTable) { fulfillmentShipment ->
            addEq(fulfillmentShipment.fulfillmentRequestToken, fulfillmentRequestToken)
            addIsNotNull(fulfillmentShipment.shipmentToken)
        }.list()
    }

    /**
     * Position after the last row of a page, for queries ordered by creation time and then token.
     */
    data class PageCursor(
        val createdAt: DateTime,
        val token: Token<FULFILLMENT_SHIPMENT>,
    )

    fun findPushable(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        after: PageCursor?,
        maxResults: Int,
    ): List<DbFulfillmentShipment> {
        return session.createYawnCriteria(DbFulfillmentShipmentTable) { fulfillmentShipment ->
            addIsNull(fulfillmentShipment.shipmentToken)
            addEq(fulfillmentShipment.fulfillmentVendor, fulfillmentVendor)
            addIsNull(fulfillmentShipment.pushExclusionReason)
            addAfter(fulfillmentShipment, after)
            orderAsc(fulfillmentShipment.createdAt)
            orderAsc(fulfillmentShipment.token)
        }.maxResults(maxResults).list()
    }

    fun findLinkedWithPendingDelivery(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        after: PageCursor?,
        maxResults: Int,
    ): List<DbFulfillmentShipment> {
        return session.createYawnCriteria(DbFulfillmentShipmentTable) { fulfillmentShipment ->
            addIsNotNull(fulfillmentShipment.pendingDeliveredAt)
            addIsNotNull(fulfillmentShipment.shipmentToken)
            addEq(fulfillmentShipment.fulfillmentVendor, fulfillmentVendor)
            addAfter(fulfillmentShipment, after)
            orderAsc(fulfillmentShipment.createdAt)
            orderAsc(fulfillmentShipment.token)
        }.maxResults(maxResults).list()
    }

    private fun EntityYawnQueryScope<DbFulfillmentShipment, DbFulfillmentShipmentTableDef<DbFulfillmentShipment>>.addAfter(
        fulfillmentShipment: DbFulfillmentShipmentTableDef<DbFulfillmentShipment>,
        after: PageCursor?,
    ) {
        if (after == null) {
            return
        }
        addOr(
            YawnRestrictions.gt(fulfillmentShipment.createdAt, after.createdAt),
            YawnRestrictions.and(
                YawnRestrictions.eq(fulfillmentShipment.createdAt, after.createdAt),
                YawnRestrictions.gt(fulfillmentShipment.token, after.token),
            ),
        )
    }

    fun singleOrNullByVendorAndExternalShipmentId(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
    ): DbFulfillmentShipment? {
        return session.createYawnCriteria(DbFulfillmentShipmentTable) { fulfillmentShipment ->
            addEq(fulfillmentShipment.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentShipment.externalShipmentId, externalShipmentId)
        }.uniqueResult()
    }
}
