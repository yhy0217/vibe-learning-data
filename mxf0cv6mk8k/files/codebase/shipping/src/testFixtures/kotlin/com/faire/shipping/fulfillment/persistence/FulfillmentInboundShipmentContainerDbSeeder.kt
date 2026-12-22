package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentContainerDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory,
) {
    fun seed(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerType: ContainerType = ContainerType.BOX,
        containerNumber: Int = 1,
        status: Status = Status.AWAITING,
        externalContainerId: String? = null,
        vendorStatus: String? = null,
        carrier: String? = null,
        trackingCode: String? = null,
        deletedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> = transactor.callPrimary { session ->
        val dbInboundShipmentContainer = dbFulfillmentInboundShipmentContainerFactory.create(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            containerType = containerType,
            containerNumber = containerNumber,
            status = status,
            carrier = carrier,
            trackingCode = trackingCode,
            externalContainerId = externalContainerId,
            vendorStatus = vendorStatus,
        )
        if (deletedAt != null) {
            dbInboundShipmentContainer.markDeleted(deletedAt)
            session.update(dbInboundShipmentContainer)
        }
        dbInboundShipmentContainer.token
    }
}
