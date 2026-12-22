package com.faire.shipping.backend_views

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.createAddress
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingAddressSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        token: Token<TokenType.ADDRESS>? = null,
        name: String = "Test Recipient",
        address1: String = "123 Test St",
        address2: String? = null,
        city: String = "San Francisco",
        state: LegacyStateOrProvince? = LegacyStateOrProvince.CA,
        stateOrProvince: StateOrProvince? = null,
        postalCode: String = "94105",
        country: Country = Country.USA,
        active: Boolean = true,
        retailerToken: Token<TokenType.RETAILER>? = null,
    ): Token<TokenType.ADDRESS> = serviceEventFixture.createAddress(
        token = token ?: Token.generate(),
        name = name,
        address1 = address1,
        address2 = address2,
        city = city,
        state = state,
        stateOrProvince = stateOrProvince,
        postalCode = postalCode,
        country = country,
        active = active,
        retailerToken = retailerToken,
    ).token
}
