package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.shipping.AutoReimbursementProfile
import com.faire.shipments.createAutoReimbursementProfile
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingAutoReimbursementProfileSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) {
    fun create(
        brandToken: Token<BRAND>? = null,
        state: AutoReimbursementProfile.State = AutoReimbursementProfile.State.ACTIVE,
    ): Token<BRAND> = serviceEventFixture.createAutoReimbursementProfile(
        brandToken = brandToken ?: Token.generate(),
        state = state,
    ).token
}
