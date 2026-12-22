package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealShipWithFaireAvailabilityServicesOverrideService @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    writer: ShipWithFaireAvailabilityServicesOverrideWriter,
) : ShipWithFaireAvailabilityServicesOverrideService,
    ShipWithFaireAvailabilityServicesOverrideWriter by writer {

    override fun getAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
    ): List<ShipWithFaireAvailabilityServicesOverride> {
        return transactor.callReplicaReadOnly { session ->
            ShipWithFaireAvailabilityServicesOverrideQueries.findActiveByBrandToken(session, brandToken)
        }.map { wireAdapter.toWire(it) }
    }
}
