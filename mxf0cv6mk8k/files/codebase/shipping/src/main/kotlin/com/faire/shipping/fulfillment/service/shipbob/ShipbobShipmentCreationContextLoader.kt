package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentCreationContextLoader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun load(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): ShipbobShipmentCreationContext {
        return transactor.callReplicaReadOnly { session ->
            val fulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            val sourceOrder = sourceOrder(session, fulfillmentRequest)
            ShipbobShipmentCreationContext(
                sourceOrder = sourceOrder,
                externalOrderId = fulfillmentRequest.externalOrderId,
                linkedExternalShipmentIds = FulfillmentShipmentQueries
                    .findLinkedByFulfillmentRequestToken(session, fulfillmentRequestToken)
                    .mapNotNullToSet { it.externalShipmentId },
                estimateResidentialSurcharge = sourceOrder is ShipbobSourceOrder.BrandOrder &&
                    hasResidentialShippingAddress(session, fulfillmentRequest),
            )
        }
    }

    fun loadSourceOrder(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): ShipbobSourceOrder {
        return transactor.callReplicaReadOnly { session ->
            sourceOrder(session, FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken))
        }
    }

    private fun sourceOrder(session: ReadSession, fulfillmentRequest: DbFulfillmentRequest): ShipbobSourceOrder {
        val sourceOrderReferenceId = fulfillmentRequest.sourceOrderReferenceId
        if (FulfillmentRequestSourceResolver.isFulfillmentOrderReference(sourceOrderReferenceId)) {
            return ShipbobSourceOrder.BatchedOrder
        }
        val brandOrderToken = sourceOrderReferenceId?.toToken<BRAND_ORDER>()
            ?: error("No brand order token found for fulfillment request ${fulfillmentRequest.token.id}")
        return ShipbobSourceOrder.BrandOrder(ShippingBrandOrderViewQueries.findByToken(session, brandOrderToken).brandToken)
    }

    companion object {
        fun hasResidentialShippingAddress(session: ReadSession, fulfillmentRequest: DbFulfillmentRequest): Boolean =
            ShippingAddressQueries.findByTokenOrNull(session, fulfillmentRequest.shippingAddressToken)
                ?.uspsType == Address.UspsType.RESIDENTIAL
    }
}
