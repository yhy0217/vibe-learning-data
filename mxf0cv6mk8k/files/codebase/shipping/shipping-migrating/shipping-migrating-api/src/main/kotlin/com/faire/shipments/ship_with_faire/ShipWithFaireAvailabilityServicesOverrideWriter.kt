package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride

interface ShipWithFaireAvailabilityServicesOverrideWriter {
    fun createAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ): ShipWithFaireAvailabilityServicesOverride

    fun updateAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: List<CarrierServiceOverride>,
    ): List<ShipWithFaireAvailabilityServicesOverride>
}
