package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentDetails
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDetailsReader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val inboundShipmentFulfillmentCenterReader: InboundShipmentFulfillmentCenterReader,
) {
    fun findOrNull(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): InboundShipmentDetails? {
        val (details, fulfillmentCenterToken) = transactor.callPrimaryReadOnly { session ->
            val dbInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrand(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                brandToken = brandToken,
            ) ?: return@callPrimaryReadOnly null
            val details = FulfillmentInboundShipmentDetailsMapper.toDetails(
                session = session,
                dbInboundShipment = dbInboundShipment,
                dbContainers = FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = inboundShipmentToken,
                ),
                dbItems = FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = inboundShipmentToken,
                ),
            )
            Pair(details, dbInboundShipment.fulfillmentCenterToken)
        } ?: return null

        return details.copy(
            fulfillmentCenter = fulfillmentCenterToken?.let { inboundShipmentFulfillmentCenterReader.findByTokenOrNull(it) },
        )
    }
}
