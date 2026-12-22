package com.faire.shipping.backend_views

import com.faire.brand.createBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingBrandSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        token: Token<BRAND> = Token.generate(),
        active: Boolean = true,
    ): Token<BRAND> = serviceEventFixture.createBrand(token = token, active = active).token
}
