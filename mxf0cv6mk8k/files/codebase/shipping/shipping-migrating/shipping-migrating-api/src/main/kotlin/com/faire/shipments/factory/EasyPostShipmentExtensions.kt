package com.faire.shipments.factory

import com.faire.core.protos.ShipmentVendorFacadeMapper
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostShipment

/**
 * Extracts an [EasyPostShipment] suitable for use as `easyPostSourceShipment` on a
 * `ShipmentEntityWriteRequest`. Returns null when the source shipment has no EasyPost shipment id —
 * that is the same trigger the writer uses to decide whether to materialize a `DbEasyPostShipment`.
 */
fun Shipment.toEasyPostSourceShipment(): EasyPostShipment? {
    val id = easyPostShipmentId ?: return null
    return EasyPostShipment(
        id = id,
        parcel = ShipmentVendorFacadeMapper.resolvedEasyPostParcel(this),
        forms = ShipmentVendorFacadeMapper.resolvedEasyPostForms(this),
        customs_info = ShipmentVendorFacadeMapper.resolvedEasyPostCustomsInfo(this),
        order_id = easyPostOrderId,
        account = ShipmentVendorFacadeMapper.resolvedEasyPostAccount(this),
    )
}
