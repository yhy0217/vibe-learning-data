package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.createShipWithFaireAvailabilityServicesOverride
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class ShippingShipWithFaireAvailabilityServicesOverrideSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        brandToken: Token<BRAND>,
        carrier: String,
        service: String,
        token: Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE>? = null,
        deletedAt: DateTime? = null,
    ): Token<SHIP_WITH_FAIRE_AVAILABILITY_SERVICES_OVERRIDE> =
        serviceEventFixture.createShipWithFaireAvailabilityServicesOverride(
            token = token ?: Token.generate(),
            brandToken = brandToken,
            carrier = carrier,
            service = service,
            deletedAt = deletedAt,
        ).token
}
