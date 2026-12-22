package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainerTable

object FulfillmentInboundShipmentContainerQueries :
    EntityWithTokenQueries<DbFulfillmentInboundShipmentContainer, FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>(
        DbFulfillmentInboundShipmentContainer::class.java,
    ) {
    fun findByInboundShipmentToken(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        includeDeleted: Boolean = false,
    ): List<DbFulfillmentInboundShipmentContainer> {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentContainerTable) { containers ->
            addEq(containers.inboundShipmentToken, inboundShipmentToken)
            if (!includeDeleted) {
                addIsNull(containers.deletedAt)
            }
        }.list()
    }
}
