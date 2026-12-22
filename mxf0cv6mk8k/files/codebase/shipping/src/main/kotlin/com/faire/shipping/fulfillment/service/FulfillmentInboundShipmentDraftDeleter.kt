package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftDeleter @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
) {
    fun delete(brandToken: Token<BRAND>, inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        val now = clock.currentDateTime()
        transactor.callPrimary { session ->
            val dbInboundShipment = FulfillmentInboundShipmentQueries
                .singleOrNullByTokenAndBrandForUpdate(session, inboundShipmentToken, brandToken)
                ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
            if (dbInboundShipment.deletedAt != null) return@callPrimary

            if (!dbInboundShipment.isEditable) {
                throw ApiException.conflict("Inbound shipment is ${dbInboundShipment.status} and can't be deleted")
            }

            dbInboundShipment.markDeleted(now)
            session.update(dbInboundShipment)
        }
    }
}
