package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.createBrandShippingCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class ShippingBrandShippingCarrierSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        brandToken: Token<BRAND>,
        shipmentCarrier: ShipmentCarrier,
        token: Token<BRAND_SHIPPING_CARRIER>? = null,
        deletedAt: DateTime? = null,
    ): Token<BRAND_SHIPPING_CARRIER> = serviceEventFixture.createBrandShippingCarrier(
        token = token ?: Token.generate(),
        brandToken = brandToken,
        shipmentCarrier = shipmentCarrier,
        deletedAt = deletedAt,
    ).token
}
