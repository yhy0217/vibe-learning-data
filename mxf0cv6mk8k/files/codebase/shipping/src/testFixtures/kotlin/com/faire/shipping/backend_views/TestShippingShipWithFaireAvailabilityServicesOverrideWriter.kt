package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.ship_with_faire.CarrierServiceOverrideUtils
import com.faire.shipments.ShipWithFaireAvailabilityServicesOverrideQueries
import com.faire.shipments.ship_with_faire.ShipWithFaireAvailabilityServicesOverrideWriter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TestShippingShipWithFaireAvailabilityServicesOverrideWriter @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val seeder: ShippingShipWithFaireAvailabilityServicesOverrideSeeder,
) : ShipWithFaireAvailabilityServicesOverrideWriter {

    override fun createAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ): ShipWithFaireAvailabilityServicesOverride {
        val existing = transactor.callReplicaReadOnly { session ->
            ShipWithFaireAvailabilityServicesOverrideQueries.findActiveByBrandToken(session, brandToken)
                .firstOrNull { it.carrierServiceOverride() == carrierServiceOverride }
        }
        if (existing != null) {
            return wireAdapter.toWire(existing)
        }

        publish(brandToken, carrierServiceOverride)
        return toOverride(brandToken, carrierServiceOverride)
    }

    override fun updateAllowedCarrierServiceOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: List<CarrierServiceOverride>,
    ): List<ShipWithFaireAvailabilityServicesOverride> {
        val (kept, removed) = transactor.callReplicaReadOnly { session ->
            ShipWithFaireAvailabilityServicesOverrideQueries.findActiveByBrandToken(session, brandToken)
        }.partition { it.carrierServiceOverride() in carrierServiceOverrides }

        for (entity in removed) {
            seeder.create(
                brandToken = brandToken,
                carrier = entity.carrier,
                service = entity.service,
                token = entity.token,
                deletedAt = clock.currentDateTime(),
            )
        }

        val missing = carrierServiceOverrides - kept.mapToSet { it.carrierServiceOverride() }
        for (carrierServiceOverride in missing) {
            publish(brandToken, carrierServiceOverride)
        }

        return (kept.map { it.carrierServiceOverride() } + missing).map { carrierServiceOverride ->
            toOverride(brandToken, carrierServiceOverride)
        }
    }

    private fun publish(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ) {
        val carrierAndService = CarrierServiceOverrideUtils.carrierServiceOverrideToCarrierAndService(carrierServiceOverride)
        seeder.create(
            brandToken = brandToken,
            carrier = carrierAndService.carrier,
            service = carrierAndService.service,
        )
    }

    private fun toOverride(
        brandToken: Token<BRAND>,
        carrierServiceOverride: CarrierServiceOverride,
    ): ShipWithFaireAvailabilityServicesOverride {
        return ShipWithFaireAvailabilityServicesOverride(
            brandToken = brandToken.id,
            carrierServiceOverride = carrierServiceOverride,
        )
    }
}
