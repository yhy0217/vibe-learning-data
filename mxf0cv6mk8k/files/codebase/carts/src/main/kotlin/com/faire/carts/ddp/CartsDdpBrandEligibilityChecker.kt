package com.faire.carts.ddp

import com.faire.carts.persistence.BrandShippingPreferenceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.shipments.DdpSetting.ENABLE_DDP_DUTIES_SUPPRESSION
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class CartsDdpBrandEligibilityChecker @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
) : DdpBrandEligibilityChecker {
    override fun areBrandsWhitelistedForDdp(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        if (brandTokens.isEmpty() || !settings.get(ENABLE_DDP_DUTIES_SUPPRESSION)) {
            return brandTokens.associateWith { false }
        }

        val ddpWhitelistedByBrandToken = transactor.callReplicaReadOnly { session ->
            BrandShippingPreferenceQueries.getDdpWhitelistedByBrandToken(session, brandTokens)
        }

        return brandTokens.associateWith { brandToken ->
            ddpWhitelistedByBrandToken[brandToken] == true
        }
    }

    override fun isDdpWhitelisted(brandToken: Token<BRAND>): Boolean {
        return areBrandsWhitelistedForDdp(setOf(brandToken))[brandToken] == true
    }

    override fun invalidate(brandToken: Token<BRAND>) {
        // No-op: this checker has no cache, it queries the replicated table directly on every call.
    }
}
