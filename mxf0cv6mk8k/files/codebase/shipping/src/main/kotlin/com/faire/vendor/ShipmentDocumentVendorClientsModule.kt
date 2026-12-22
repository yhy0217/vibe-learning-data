package com.faire.vendor

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.documents.ShipmentDocumentApiClient
import com.faire.vendor.dhl.DhlShipmentDocumentApiClient
import com.faire.vendor.ups.UpsShipmentDocumentApiClient

internal object ShipmentDocumentVendorClientsModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<ShipmentCarrier, ShipmentDocumentApiClient>().apply {
            addBinding(ShipmentCarrier.UPS).to<UpsShipmentDocumentApiClient>()
            addBinding(ShipmentCarrier.UPS_DAP).to<UpsShipmentDocumentApiClient>()
            addBinding(ShipmentCarrier.DHL_EXPRESS).to<DhlShipmentDocumentApiClient>()
        }
    }
}
