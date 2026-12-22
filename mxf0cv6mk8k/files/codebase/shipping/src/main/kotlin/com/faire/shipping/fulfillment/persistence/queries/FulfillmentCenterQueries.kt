package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenterTable
import com.faire.shipping.proto.FulfillmentVendor

object FulfillmentCenterQueries :
    EntityWithTokenQueries<DbFulfillmentCenter, FULFILLMENT_CENTER>(DbFulfillmentCenter::class.java) {
    fun singleOrNullByVendorAndExternalFulfillmentCenterId(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        externalFulfillmentCenterId: String,
    ): DbFulfillmentCenter? {
        return session.createYawnCriteria(DbFulfillmentCenterTable) { fulfillmentCenters ->
            addEq(fulfillmentCenters.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentCenters.externalFulfillmentCenterId, externalFulfillmentCenterId)
        }.uniqueResult()
    }
}
