package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Whether the brand page shows the retailer anything about exclusivity. Applied before the exclusivity lookup, so a
 * gated-out retailer never pays for it.
 */
@Singleton
class BrandPageExclusivityGate @Inject internal constructor(
    private val settings: Settings,
) {
    fun isEnabledFor(retailerToken: Token<RETAILER>): Boolean {
        return settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915)
    }
}
