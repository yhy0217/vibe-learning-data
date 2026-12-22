package com.faire.layout.shipments

import com.faire.address.AddressUtils
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData

/**
 * The ship-to address Layout estimates delivery against for a retailer. Every caller shares the fallback order;
 * subclasses supply only the two address lookups.
 *
 * A logged-in user resolves their own active address and nothing else, so the estimate agrees with the address
 * checkout preselects. Otherwise:
 *   1. The retailer-level default ship-to address.
 *   2. The retailer's [AddressUtils.bestGeoLocation], which is also the whole answer for a token-less retailer.
 */
internal abstract class RetailerShipToAddressPrecedence {
    fun resolve(retailer: Retailer?, userToken: Token<USER>?): ShippingCostAddressData? {
        val bestLocation = AddressUtils.bestGeoLocation(retailer)?.let { ShippingCostAddressData.fromAddress(it) }
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return bestLocation

        if (userToken != null) {
            return getUserActiveAddress(userToken)
        }

        return getDefaultShipToAddress(retailerToken) ?: bestLocation
    }

    protected abstract fun getUserActiveAddress(userToken: Token<USER>): ShippingCostAddressData?

    protected abstract fun getDefaultShipToAddress(retailerToken: Token<RETAILER>): ShippingCostAddressData?
}
