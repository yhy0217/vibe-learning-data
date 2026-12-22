package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipmentTable
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

object FulfillmentRequestQueries :
    EntityWithTokenQueries<DbFulfillmentRequest, FULFILLMENT_REQUEST>(DbFulfillmentRequest::class.java) {

    fun findPushedUnshippedTokensWithSourceOrderReference(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        fulfillmentStatus: FulfillmentStatus,
    ): List<Pair<Token<FULFILLMENT_REQUEST>, String?>> {
        return session.createYawnProjectedCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
            addEq(fulfillmentRequest.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentRequest.pushStatus, PushStatus.PUSHED)
            addEq(fulfillmentRequest.fulfillmentStatus, fulfillmentStatus)

            addNotExists(
                DbFulfillmentShipmentTable.forSubQuery(),
            ) { fulfillmentShipment ->
                addEq(fulfillmentShipment.fulfillmentRequestToken, fulfillmentRequest.token)
            }

            orderAsc(fulfillmentRequest.pushedAt)
            orderAsc(fulfillmentRequest.token)
            project(YawnProjections.pair(fulfillmentRequest.token, fulfillmentRequest.sourceOrderReferenceId))
        }.list()
    }

    fun existsByFulfillmentOrderToken(
        session: ReadSession,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): Boolean {
        return session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
            addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
        }.exists()
    }

    fun findTokensReadyToPushToVendor(
        session: ReadSession,
        now: DateTime,
    ): List<Token<FULFILLMENT_REQUEST>> {
        return session.createYawnProjectedCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
            addLt(fulfillmentRequest.startFulfillmentAt, now)
            addEq(fulfillmentRequest.pushStatus, PushStatus.NOT_PUSHED)
            project(fulfillmentRequest.token)
        }.list()
    }

    /**
     * Finds requests pushed before [pushedBefore] that are still PROCESSING or VENDOR_EXCEPTION and for which no
     * fulfillment shipment was ever recorded, i.e. candidates for shipment reconciliation because the vendor's shipped
     * webhook was missed or rejected.
     *
     * Ages on [DbFulfillmentRequest.pushedAt]. Rows with null `pushedAt` (e.g. pushed before that column existed) are
     * excluded. Oldest candidates first.
     *
     * Mid-loop / partial ingest failures are intentionally not re-queued here: once any fulfillment shipment exists,
     * the request leaves this candidate set.
     */
    fun findTokensStuckWithoutShipments(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        pushedBefore: DateTime,
    ): List<Token<FULFILLMENT_REQUEST>> {
        return session.createYawnProjectedCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
            addEq(fulfillmentRequest.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentRequest.pushStatus, PushStatus.PUSHED)
            addIn(
                fulfillmentRequest.fulfillmentStatus,
                FulfillmentStatus.PROCESSING,
                FulfillmentStatus.VENDOR_EXCEPTION,
            )
            addLt(fulfillmentRequest.pushedAt, pushedBefore)

            addNotExists(
                DbFulfillmentShipmentTable.forSubQuery(),
            ) { fulfillmentShipment ->
                addEq(fulfillmentShipment.fulfillmentRequestToken, fulfillmentRequest.token)
            }

            orderAsc(fulfillmentRequest.pushedAt)
            project(fulfillmentRequest.token)
        }.list()
    }
}
