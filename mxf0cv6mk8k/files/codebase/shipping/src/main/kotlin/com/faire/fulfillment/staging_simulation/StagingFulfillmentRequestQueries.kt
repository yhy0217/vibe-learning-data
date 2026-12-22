package com.faire.fulfillment.staging_simulation

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatchesTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItemTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestTable
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.criterion.MatchMode
import org.joda.time.DateTime

internal object StagingFulfillmentRequestQueries {
    fun singleOrNullByFulfillmentOrderToken(
        session: ReadSession,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): DbFulfillmentRequest? {
        return session.createYawnCriteria(DbFulfillmentRequestTable) { fulfillmentRequest ->
            addEq(fulfillmentRequest.fulfillmentOrderToken, fulfillmentOrderToken)
        }.uniqueResult()
    }

    fun findTokensReadyToPushToVendor(session: ReadSession, now: DateTime): List<Token<FULFILLMENT_REQUEST>> {
        return session.createYawnProjectedCriteria(DbFulfillmentRequestTable) { request ->
            addLt(request.startFulfillmentAt, now)
            addEq(request.pushStatus, PushStatus.NOT_PUSHED)
            addNotExists(DbFulfillmentRequestItemTable.forSubQuery()) { item ->
                addEq(item.fulfillmentRequestToken, request.token)
                addExists(DbFulfillmentProductVendorMatchesTable.forSubQuery()) { match ->
                    addOr(
                        YawnRestrictions.like(match.vendorProductId, SimulatedFulfillmentVendorIds.PREFIX, MatchMode.START),
                        YawnRestrictions.like(match.vendorInventoryId, SimulatedFulfillmentVendorIds.PREFIX, MatchMode.START),
                    )
                    addEq(match.token, item.fulfillmentProductVendorMatchToken)
                }
            }
            project(request.token)
        }.list()
    }
}
