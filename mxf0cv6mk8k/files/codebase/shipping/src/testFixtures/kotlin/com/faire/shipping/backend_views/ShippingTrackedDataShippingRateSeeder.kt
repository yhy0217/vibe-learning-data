package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.TrackedDataShippingRate.AddressSource
import com.faire.shipments.TrackedDataShippingRate.ServiceChoice
import com.faire.shipments.createTrackedDataShippingRate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class ShippingTrackedDataShippingRateSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        brandOrderToken: Token<BRAND_ORDER> = Token.generate(),
        shipmentToken: Token<SHIPMENT> = Token.generate(),
        shipFromAddressToken: Token<ADDRESS> = Token.generate(),
        shipFromAddressSource: AddressSource = AddressSource.BRAND_ORDER,
        rateCostCents: Long? = null,
        rateCurrency: CurrencyUnit? = null,
        listRateCostCents: Long? = null,
        listRateCurrency: CurrencyUnit? = null,
        retailRateCostCents: Long? = null,
        retailRateCurrency: CurrencyUnit? = null,
        faireRateCostCents: Long? = null,
        faireRateCurrency: CurrencyUnit? = null,
        uninflatedRateCostCents: Long? = null,
        uninflatedRateCurrency: CurrencyUnit? = null,
        carrier: ShipmentCarrier = ShipmentCarrier.UPS,
        service: String = "GROUND",
        brandCarrier: ShipmentCarrier = ShipmentCarrier.UPS,
        brandService: String? = null,
        serviceChoice: ServiceChoice = ServiceChoice.EXACT_SERVICE,
        token: Token<TRACKED_DATA_SHIPPING_RATE>? = null,
    ): Token<TRACKED_DATA_SHIPPING_RATE> = serviceEventFixture.createTrackedDataShippingRate(
        token = token ?: Token.generate(),
        brandOrderToken = brandOrderToken,
        shipmentToken = shipmentToken,
        shipFromAddressToken = shipFromAddressToken,
        shipFromAddressSource = shipFromAddressSource,
        rateCostCents = rateCostCents,
        rateCurrency = rateCurrency,
        listRateCostCents = listRateCostCents,
        listRateCurrency = listRateCurrency,
        retailRateCostCents = retailRateCostCents,
        retailRateCurrency = retailRateCurrency,
        faireRateCostCents = faireRateCostCents,
        faireRateCurrency = faireRateCurrency,
        uninflatedRateCostCents = uninflatedRateCostCents,
        uninflatedRateCurrency = uninflatedRateCurrency,
        carrier = carrier,
        service = service,
        brandCarrier = brandCarrier,
        brandService = brandService,
        serviceChoice = serviceChoice,
    ).token
}
