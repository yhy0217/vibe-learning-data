package com.faire.shipping.backend_views

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.retailers.createRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingRetailerSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        token: Token<TokenType.RETAILER>? = null,
        name: String? = null,
        country: Country = Country.USA,
    ): Token<TokenType.RETAILER> {
        val retailerToken = token ?: Token.generate()
        return serviceEventFixture.createRetailer(
            eventIdentifier = retailerToken,
            name = name ?: retailerToken.id,
            country = country,
        ).token
    }
}
