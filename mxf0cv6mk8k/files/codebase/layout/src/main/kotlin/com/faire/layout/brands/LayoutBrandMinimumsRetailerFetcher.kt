package com.faire.layout.brands

import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.layout.persistence.OrderMinimumOverrideQueries
import com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS
import com.faire.persistence.Transactor
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Assembles a [BrandMinimums.BrandMinimumsRetailer] for the Layout service, reading the retailer's order-minimum
 * overrides from the `order_minimum_overrides` replica.
 *
 * This exists because the overrides cannot be carried on the `Retailer` proto: `toRetailerProto` is a pure
 * extension with no session, so it cannot query. Every Layout caller that needs an effective brand minimum must
 * come through here rather than reading `Retailer.orderMinimumOverrides`, which is always empty.
 *
 * The override window is applied on read, matching [com.faire.layout.sessions.LayoutRetailerMinimumOverrideCache].
 * The monolith expires overrides by deleting the row, and that delete never reaches the replica, so read-time
 * filtering is the only thing keeping an expired override from zeroing a brand minimum permanently.
 */
@Singleton
class LayoutBrandMinimumsRetailerFetcher @Inject internal constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val transactor: Transactor,
) {
    fun get(retailer: Retailer, brandTokens: Collection<Token<BRAND>>): BrandMinimums.BrandMinimumsRetailer {
        return LayoutBrandMinimumsMapper.toBrandMinimumsRetailer(
            retailer = retailer,
            overriddenBrandTokens = overriddenBrandTokens(retailer, brandTokens),
        )
    }

    private fun overriddenBrandTokens(
        retailer: Retailer,
        brandTokens: Collection<Token<BRAND>>,
    ): List<Token<BRAND>> {
        if (brandTokens.isEmpty()) return listOf()

        val retailerToken = retailer.token!!.toToken<RETAILER>()
        val createdAfter = clock.currentDateTime().minusDays(settings.get(ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS))

        val overriddenBrandTokens = transactor.callReplicaReadOnly { session ->
            OrderMinimumOverrideQueries.getOverriddenBrandTokens(
                session = session,
                retailerToken = retailerToken,
                createdAfter = createdAfter,
            )
        }

        return brandTokens.filter { it in overriddenBrandTokens }
    }
}
