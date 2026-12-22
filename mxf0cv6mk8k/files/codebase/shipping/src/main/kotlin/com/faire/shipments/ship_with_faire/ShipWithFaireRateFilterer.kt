package com.faire.shipments.ship_with_faire

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.CarrierMessage
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.shipping_rates.data.CarrierServiceFilterData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import org.joda.time.DateTime

internal interface ShipWithFaireRateFilterer {
    fun filter(
        brandToken: Token<BRAND>,
        rates: List<ShippingRateData>,
        availableCarriers: List<CarrierInfo>,
        carrierMessages: List<CarrierMessage>,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        carrierServiceFilterData: CarrierServiceFilterData,
    ): List<ShippingRateData>

    fun filterSupportedCurrencies(
        rates: List<ShippingRateData>,
    ): List<ShippingRateData>

    fun createCarrierServiceFilterData(
        validatedAddresses: ValidatedAddresses,
        customsItemData: List<CustomsItemData>,
        brandOrderContainsFoodAndBeverageProducts: Boolean,
    ): CarrierServiceFilterData {
        return CarrierServiceFilterData(
            shipsFromCountry = validatedAddresses.fromAddress.country,
            shipsToCountry = validatedAddresses.toAddress.country,
            productOriginCountries = customsItemData.mapNotNullToSet { Country.fromIsoCode(it.originCountry) },
            brandOrderContainsFoodAndBeverageProducts = brandOrderContainsFoodAndBeverageProducts,
        )
    }
}
