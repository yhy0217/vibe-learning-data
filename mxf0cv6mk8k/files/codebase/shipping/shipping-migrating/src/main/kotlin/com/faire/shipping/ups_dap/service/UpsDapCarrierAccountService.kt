package com.faire.shipping.ups_dap.service

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingRate
import com.faire.proto.shipping.api.BrandShippingAddressUpsDapCarrierAccount

interface UpsDapCarrierAccountService {
    fun getCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount?

    fun createCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        brandEmailAddress: String?,
        userFullName: String?,
    ): BrandShippingAddressUpsDapCarrierAccount

    fun acceptTermsForBrandShippingAddressCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount

    fun declineTermsForBrandShippingAddressCarrierAccount(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
    ): BrandShippingAddressUpsDapCarrierAccount

    fun isUpsDapCarrier(
        brandToken: Token<BRAND>,
        fromAddress: Address?,
        toAddress: Address?,
        shippingRate: ShippingRate?,
    ): Boolean
}
