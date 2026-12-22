package com.faire.shipping.backend_views

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.orders.createBrandOrder
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.State.NEW
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingBrandOrderSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        retailerToken: Token<RETAILER>,
        token: Token<BRAND_ORDER>? = null,
        brandToken: Token<BRAND>? = null,
        state: BrandOrder.State = NEW,
    ): Token<BRAND_ORDER> {
        return serviceEventFixture.createBrandOrder(
            token = token ?: Token.generate(),
            retailerToken = retailerToken,
            brandToken = brandToken ?: Token.generate(),
            state = state,
            isSampleOrder = false,
            isElevateOrder = false,
            shippingAddressCountry = Country.USA,
            shipFromCountry = Country.USA,
        ).token
    }
}
