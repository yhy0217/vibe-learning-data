package com.faire.shipments.addresses

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Address

object ShippingAddressHelper {
    /**
     * Merges a request-provided address with a brand order's stored address.
     *
     * Falls back to the brand order address when no request address is given, and applies two
     * fixups when a request address is present:
     * - Fills `stateOrProvince` from the brand order address when the request omits it but the
     *   postal code and country match (workaround while the front-end does not send the field).
     * - Fills `token` from the brand order address when the request omits it (required for end
     *   shipper ID lookup).
     */
    fun getFixedAddress(address: Address?, brandOrderAddress: Address?, brandToken: Token<BRAND>?): Address {
        requireRequest(address != null || brandOrderAddress != null) { "Missing sender/receiver Address" }

        if (address == null) return brandOrderAddress!!

        var fixedAddress = address

        if (
            address.stateOrProvince == null &&
            brandOrderAddress?.postalCode == address.postalCode &&
            brandOrderAddress?.country == address.country
        ) {
            fixedAddress = fixedAddress.copy(stateOrProvince = brandOrderAddress?.stateOrProvince)
        }

        if (address.token == null && brandToken != null) {
            fixedAddress = fixedAddress.copy(token = brandOrderAddress?.token)
        }

        return fixedAddress
    }
}
