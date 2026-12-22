package com.faire.shipping.users

import com.faire.brands.ShippingBrandEvent
import com.faire.common.Token
import com.faire.common.TokenType
import jakarta.inject.Inject

/**
 * Builder for creating brand test data in shipping tests.
 *
 * This class needs to be used via a Provider to ensure fresh instances.
 */
class BrandBuilder @Inject internal constructor() {
    private var dirtyInstance = false

    /**
     * Builds a [BrandUserTester] with the configured properties.
     *
     * Note: This does not currently set up database state. The BrandUserTester
     * will have a BasicUser with all the properties needed for shipping tests.
     */
    fun build(): ShippingBrandEvent {
        check(!dirtyInstance) { "This class needs to be injected via a provider!" }
        dirtyInstance = true

        return ShippingBrandEvent(token = Token.generate<TokenType.BRAND>(), version = 1)
    }
}
