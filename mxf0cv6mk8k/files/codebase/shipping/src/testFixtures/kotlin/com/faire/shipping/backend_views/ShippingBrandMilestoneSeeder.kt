package com.faire.shipping.backend_views

import com.faire.brand.createBrandMilestone
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.UserMilestone.BrandMilestone
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingBrandMilestoneSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val shippingBrandSeeder: ShippingBrandSeeder,
) {
    fun create(
        brandToken: Token<BRAND>? = null,
        milestone: BrandMilestone,
        count: Long = 1L,
    ): Token<BRAND> {
        val token = brandToken ?: Token.generate()
        shippingBrandSeeder.create(token = token)
        serviceEventFixture.createBrandMilestone(
            brandToken = token,
            brandMilestone = milestone,
            count = count,
        )
        return token
    }
}
