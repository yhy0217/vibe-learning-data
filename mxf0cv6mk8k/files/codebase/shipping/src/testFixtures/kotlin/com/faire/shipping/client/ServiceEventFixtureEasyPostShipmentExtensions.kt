@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostAccount
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipments.EasyPostShipmentEvent

fun ServiceEventFixture.createEasyPostShipment(
    shipmentId: String,
    version: Long = 1L,
    parcel: EasyPostParcel? = null,
    forms: List<EasyPostForm> = listOf(),
    customsInfo: EasyPostCustomsInfo? = null,
    account: EasyPostAccount = EasyPostAccount.FAIRE,
    orderId: String? = null,
    refundStatus: EasyPostShipment.RefundStatus? = null,
): EasyPostShipmentEvent {
    val easyPostShipmentEvent = EasyPostShipmentEvent(
        shipmentId = shipmentId,
        version = version,
        parcel = parcel,
        forms = forms,
        customsInfo = customsInfo,
        orderId = orderId,
        account = account,
        refundStatus = refundStatus,
    )
    val owningShipmentTokens = getShipmentEvents().mapNotNull { event ->
        event.token.takeIf { event.easyPostShipmentId == shipmentId }
    }
    check(owningShipmentTokens.isNotEmpty()) {
        "No shipment event references EasyPost shipment $shipmentId; create the shipment first"
    }
    for (owningShipmentToken in owningShipmentTokens) {
        updateShipment(owningShipmentToken) { it.copy(easyPostShipment = easyPostShipmentEvent) }
    }
    return easyPostShipmentEvent
}

fun ServiceEventFixture.easyPostShipmentForIdOrNull(shipmentId: String): EasyPostShipmentEvent? =
    getShipmentEvents().firstNotNullOfOrNull { event ->
        event.easyPostShipment?.takeIf { event.easyPostShipmentId == shipmentId }
    }
