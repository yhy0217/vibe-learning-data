package com.faire.brand.header

import com.faire.address.Country
import com.faire.brand.ShippingDetailsDutiesStatus
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer

object BrandPageDdpWhitelistedInfoResolver {
    fun shouldShowDdpWhitelistedInfo(
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        brand: Brand,
        retailer: Retailer?,
    ): Boolean {
        if (shipmentDutiesStatus != ShippingDetailsDutiesStatus.NO_DUTIES) return true

        // The duties status uses the brand's resolved ship-from address, which can be a domestic forwarder/FBF
        // origin in the retailer's own country even when the brand itself is based abroad, causing it to report
        // NO_DUTIES. Fall back to the brand's basedIn country (rather than the resolved ship-from country) so DDP is
        // still shown for these brands.
        val brandBasedInCountry = Country.fromIsoCode(brand.basedIn)
        val retailerCountry = Country.fromIsoCode(retailer?.country)
        return brandBasedInCountry != null && retailerCountry != null && brandBasedInCountry != retailerCountry
    }
}
