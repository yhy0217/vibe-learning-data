package com.faire.shipping.fulfillment.service.shipbob

import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext

internal data class ShipbobShipmentCreationContext(
    val sourceOrder: ShipbobSourceOrder,
    val externalOrderId: String?,
    val linkedExternalShipmentIds: Set<String>,
    val estimateResidentialSurcharge: Boolean,
) {
    val credentialContext: FulfillmentCredentialContext
        get() = when (sourceOrder) {
            is ShipbobSourceOrder.BrandOrder -> FulfillmentCredentialContext.BrandAccount(sourceOrder.brandToken)
            ShipbobSourceOrder.BatchedOrder -> FulfillmentCredentialContext.ParentAccount(FaireAccount.SHIPBOB)
        }
}
