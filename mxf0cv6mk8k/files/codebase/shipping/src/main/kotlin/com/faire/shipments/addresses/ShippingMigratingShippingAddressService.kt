package com.faire.shipments.addresses

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.Address
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingMigratingShippingAddressService @Inject constructor() : ShippingAddressService {

    override fun getValidatedAddresses(
        brandOrderToken: Token<BRAND_ORDER>,
        senderAddress: Address?,
        recipientAddress: Address?,
    ): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = toExpandedAddress(senderAddress),
            toAddress = toExpandedAddress(recipientAddress),
        )
    }

    override fun getValidatedAddresses(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        senderAddress: Address,
        recipientAddress: Address,
    ): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = toExpandedAddress(senderAddress),
            toAddress = toExpandedAddress(recipientAddress),
        )
    }

    private fun toExpandedAddress(address: Address?): ExpandedAddress {
        requireNotNull(address) { "Address must not be null" }
        return ExpandedAddress(
            address = address,
            company = "",
            email = null,
            phoneNumber = null,
        )
    }
}
