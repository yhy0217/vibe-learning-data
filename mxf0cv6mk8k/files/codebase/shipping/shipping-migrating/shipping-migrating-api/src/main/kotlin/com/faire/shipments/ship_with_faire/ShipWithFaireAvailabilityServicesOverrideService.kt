package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride

interface ShipWithFaireAvailabilityServicesOverrideService : ShipWithFaireAvailabilityServicesOverrideWriter {
    fun getAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
    ): List<ShipWithFaireAvailabilityServicesOverride>
}
