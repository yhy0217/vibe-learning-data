package com.faire.shipping.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideWriter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingReadOnlyShipWithFaireAvailabilityServicesOverrideWriter @Inject constructor() :
    ShipWithFaireAvailabilityServicesOverrideWriter {

    override fun createAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ): ShipWithFaireAvailabilityServicesOverride = throw readOnly()

    override fun updateAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: List<CarrierServiceOverride>,
    ): List<ShipWithFaireAvailabilityServicesOverride> = throw readOnly()

    // TODO: allow shipping writes when shipping profile functionality starts moving to the shipping service
    private fun readOnly(): UnsupportedOperationException = UnsupportedOperationException(
        "ship_with_faire_available_services_overrides is owned by the backend monolith; " +
            "the shipping service only reads its replicated view",
    )
}
