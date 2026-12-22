package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandShippingPreferenceQueries
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.shipments.DdpSetting.ENABLE_DDP_DUTIES_SUPPRESSION
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Layout's version of the monolith's RealDdpBrandEligibilityChecker, reading the replicated
 * `brand_shipping_preferences` view instead of the shipping-owned table.
 *
 * Brands with no replicated preference row report false, matching the monolith, where a brand with no shipping
 * preference row is likewise not DDP whitelisted.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutDdpBrandEligibilityChecker @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
) : DdpBrandEligibilityChecker {
    override fun areBrandsWhitelistedForDdp(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        if (brandTokens.isEmpty() || !settings.get(ENABLE_DDP_DUTIES_SUPPRESSION)) {
            return brandTokens.associateWith { false }
        }

        val whitelistedBrandTokens = transactor.callReplicaReadOnly { session ->
            BrandShippingPreferenceQueries.ddpWhitelistedBrands(session, brandTokens)
        }

        return brandTokens.associateWith { it in whitelistedBrandTokens }
    }

    override fun isDdpWhitelisted(brandToken: Token<BRAND>): Boolean {
        return areBrandsWhitelistedForDdp(setOf(brandToken))[brandToken] == true
    }

    // No-op: this checker always reads live from the replica, so there's nothing to evict.
    override fun invalidate(brandToken: Token<BRAND>) {
    }
}
