package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChangeTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentTable
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentTestHelper @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun assertStoredHeader(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: DbFulfillmentInboundShipment.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentQueries.findByToken(session, inboundShipmentToken).assertions()
        }
    }

    fun assertStoredHeaders(
        brandToken: Token<BRAND>,
        assertions: List<DbFulfillmentInboundShipment>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
                addEq(inboundShipments.brandToken, brandToken)
            }.list().assertions()
        }
    }

    fun assertStoredContainers(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: List<DbFulfillmentInboundShipmentContainer>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                includeDeleted = true,
            ).assertions()
        }
    }

    fun assertStoredItems(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: List<DbFulfillmentInboundShipmentItem>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                includeDeleted = true,
            ).assertions()
        }
    }

    fun findLiveContainerTokensByNumber(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): Map<Int, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>> = transactor.callPrimaryReadOnly { session ->
        FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(session, inboundShipmentToken)
            .associate { it.containerNumber to it.token }
    }

    fun assertStoredStatusChanges(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: List<DbFulfillmentInboundShipmentStatusChange>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbFulfillmentInboundShipmentStatusChangeTable) { statusChanges ->
                addEq(statusChanges.inboundShipmentToken, inboundShipmentToken)
            }.list().assertions()
        }
    }
}
