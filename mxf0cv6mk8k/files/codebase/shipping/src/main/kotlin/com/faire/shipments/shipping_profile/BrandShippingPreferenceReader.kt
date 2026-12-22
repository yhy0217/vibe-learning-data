package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import jakarta.inject.Inject

/**
 * Reads brand shipping preferences through the default transactor and returns plain data, for callers on the
 * `@CrdbDefaultCustom` transactor (`brand_shipping_preferences` is not registered there).
 */
class BrandShippingPreferenceReader @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun isShippingInsuranceDisabledByDefault(brandToken: Token<BRAND>): Boolean {
        return transactor.callPrimary { session ->
            BrandShippingPreferenceQueries.getBrandShippingPreferenceForBrand(session, brandToken)
                ?.shippingInsuranceDisabledByDefault ?: false
        }
    }
}
