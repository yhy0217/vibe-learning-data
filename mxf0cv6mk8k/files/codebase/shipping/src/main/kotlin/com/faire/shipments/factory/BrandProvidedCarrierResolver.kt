package com.faire.shipments.factory

import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier

internal object BrandProvidedCarrierResolver {
    private val NON_BRAND_SELECTABLE_CARRIERS = setOf(ShipmentCarrier.UPS_DAP, ShipmentCarrier.UPS_SUREPOST)

    fun resolve(
        shipmentType: Shipment.ShipmentType?,
        provider: ShipmentCarrier?,
        brandProvidedShippingProviderName: String?,
    ): ShipmentCarrier? {
        if (provider != null) return provider
        if (shipmentType != Shipment.ShipmentType.PARCEL && shipmentType != Shipment.ShipmentType.PALLET) return null
        if (brandProvidedShippingProviderName.isNullOrBlank()) return null
        return ShipmentCarrier.carrierFromStringForShipmentType(brandProvidedShippingProviderName.trim(), shipmentType)
            ?.takeIf { it !in NON_BRAND_SELECTABLE_CARRIERS }
    }
}
