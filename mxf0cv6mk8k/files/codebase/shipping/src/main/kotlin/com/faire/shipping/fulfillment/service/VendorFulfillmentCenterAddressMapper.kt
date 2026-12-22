package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.common.trimToNull
import com.faire.proto.data.Address

internal object VendorFulfillmentCenterAddressMapper {
    fun toAddressOrNull(
        vendorFulfillmentCenter: FulfillmentInboundShipmentFulfillmentCenterResponse,
    ): Address? {
        val streetAddress = vendorFulfillmentCenter.address1?.trimToNull() ?: return null
        val postalCode = vendorFulfillmentCenter.zipCode?.trimToNull() ?: return null
        val countryAlpha3 = vendorFulfillmentCenter.country?.trimToNull()?.toCountryAlpha3OrNull() ?: return null

        return Address(
            name = vendorFulfillmentCenter.name?.trimToNull(),
            address1 = streetAddress,
            address2 = vendorFulfillmentCenter.address2?.trimToNull(),
            city = vendorFulfillmentCenter.city?.trimToNull(),
            state = vendorFulfillmentCenter.state?.trimToNull(),
            postalCode = postalCode,
            country = countryAlpha3,
            phoneNumber = vendorFulfillmentCenter.phoneNumber?.trimToNull(),
            timeZone = FulfillmentCenterTimezoneNormalizer.toIanaOrNull(vendorFulfillmentCenter.timezone),
            source = Address.Source.ADMIN,
        )
    }
}

private fun String.toCountryAlpha3OrNull(): String? {
    val parsed = Country.fromIsoCode(this) ?: Country.from(this)
    return parsed?.iso3166alpha3?.name
}
