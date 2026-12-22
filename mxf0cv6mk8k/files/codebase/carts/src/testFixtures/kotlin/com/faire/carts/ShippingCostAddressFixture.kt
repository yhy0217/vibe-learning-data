package com.faire.carts

import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.data.ShippingCostAddressData

internal object ShippingCostAddressFixture {
    fun create(
        token: Token<ADDRESS> = Token.generate(),
        country: Country? = Country.USA,
        state: StateOrProvince? = StateOrProvince.USA_CA,
        city: String? = "Beverly Hills",
        postalCode: String? = "90210",
        latLong: LatLong? = null,
        uspsType: Address.UspsType? = null,
    ): ShippingCostAddressData {
        return ShippingCostAddressData(
            token = token,
            country = country,
            state = state,
            city = city,
            postalCode = postalCode,
            latLong = latLong,
            uspsType = uspsType,
        )
    }
}
