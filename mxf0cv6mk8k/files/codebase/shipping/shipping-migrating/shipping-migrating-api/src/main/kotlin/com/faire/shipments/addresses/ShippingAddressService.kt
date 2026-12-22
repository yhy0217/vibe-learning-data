package com.faire.shipments.addresses

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.Address
import com.faire.shipments.addresses.data.ValidatedAddresses

interface ShippingAddressService {
    fun getValidatedAddresses(
        brandOrderToken: Token<BRAND_ORDER>,
        senderAddress: Address?,
        recipientAddress: Address?,
    ): ValidatedAddresses

    fun getValidatedAddresses(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        senderAddress: Address,
        recipientAddress: Address,
    ): ValidatedAddresses
}
