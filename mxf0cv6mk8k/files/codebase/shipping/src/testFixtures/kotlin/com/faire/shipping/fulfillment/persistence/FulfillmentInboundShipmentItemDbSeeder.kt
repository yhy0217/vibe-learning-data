package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.LocalDate

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentItemDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory,
) {
    fun seed(
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        vendorInventoryId: String? = null,
        expectedQuantity: Int = 1,
        receivedQuantity: Int? = null,
        stowedQuantity: Int? = null,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productToken: Token<PRODUCT>? = null,
        lotNumber: String? = null,
        lotExpirationDate: LocalDate? = null,
        deletedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM> = transactor.callPrimary { session ->
        val dbInboundShipmentItem = dbFulfillmentInboundShipmentItemFactory.create(
            session = session,
            container = FulfillmentInboundShipmentContainerQueries.findByToken(session, inboundShipmentContainerToken),
            vendorInventoryId = vendorInventoryId,
            expectedQuantity = expectedQuantity,
            receivedQuantity = receivedQuantity,
            stowedQuantity = stowedQuantity,
            productOptionToken = productOptionToken,
            productToken = productToken,
            lotNumber = lotNumber,
            lotExpirationDate = lotExpirationDate,
        )
        if (deletedAt != null) {
            dbInboundShipmentItem.markDeleted(deletedAt)
            session.update(dbInboundShipmentItem)
        }
        dbInboundShipmentItem.token
    }
}
