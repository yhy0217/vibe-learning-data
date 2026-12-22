package com.faire.shipping.fulfillment.service.shipbob

import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.ARRIVED
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.AWAITING
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.CANCELLED
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.COMPLETED
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.COUNTING
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.INTERNAL_TRANSFER
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.STOWING
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

internal fun ShipbobReceivingBoxStatus.toContainerStatus(): ContainerStatus = when (this) {
    AWAITING -> ContainerStatus.AWAITING
    ARRIVED -> ContainerStatus.ARRIVED
    COUNTING, STOWING, INTERNAL_TRANSFER -> ContainerStatus.RECEIVING
    COMPLETED -> ContainerStatus.STOWED
    CANCELLED -> ContainerStatus.CANCELLED
}
