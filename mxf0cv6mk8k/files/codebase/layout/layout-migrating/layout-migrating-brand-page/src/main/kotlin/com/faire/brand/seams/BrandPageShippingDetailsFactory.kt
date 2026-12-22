package com.faire.brand.seams

import com.faire.brand.ShippingDetailsDutiesStatus
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingDetails

interface BrandPageShippingDetailsFactory {
    /**
     * The header's shipping details for [brand], with the delivery estimate to the viewer's ship-to address.
     * [isForFbfBenefits] selects the Faire Source shipping copy.
     */
    fun build(
        brand: Brand,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingDisplayText: PromoDisplayInfo?,
        isForFbfBenefits: Boolean,
    ): ShippingDetails?

    /**
     * The duties status of an order from [brand] shipped to [retailer], using the brand's resolved ship-from country
     * (the US when it has none) and the retailer's insider benefits with the brand.
     */
    fun getShipmentDutiesStatus(
        brand: Brand,
        retailer: Retailer?,
        insiderBrandBenefits: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): ShippingDetailsDutiesStatus
}
