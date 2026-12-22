package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

@Singleton
class FakeShipWithFaireAvailabilityServicesOverrideService @Inject constructor() :
    ShipWithFaireAvailabilityServicesOverrideService,
    ResettableFake {
    private val overridesByBrand = ConcurrentHashMap<String, List<CarrierServiceOverride>>()

    override fun getAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
    ): List<ShipWithFaireAvailabilityServicesOverride> {
        return overridesByBrand[brandToken.id].orEmpty().map { carrierServiceOverride ->
            ShipWithFaireAvailabilityServicesOverride(
                brandToken = brandToken.id,
                carrierServiceOverride = carrierServiceOverride,
            )
        }
    }

    override fun createAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ): ShipWithFaireAvailabilityServicesOverride {
        overridesByBrand.merge(brandToken.id, listOf(carrierServiceOverride)) { current, added ->
            (current + added).distinct()
        }
        return ShipWithFaireAvailabilityServicesOverride(
            brandToken = brandToken.id,
            carrierServiceOverride = carrierServiceOverride,
        )
    }

    override fun updateAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: List<CarrierServiceOverride>,
    ): List<ShipWithFaireAvailabilityServicesOverride> {
        overridesByBrand[brandToken.id] = carrierServiceOverrides
        return getAllowedCarrierServiceOverride(brandToken)
    }

    override fun reset() {
        overridesByBrand.clear()
    }
}
