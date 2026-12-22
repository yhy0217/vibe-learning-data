package com.faire.layout.sessions

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.OrderMinimumOverrideQueries
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.ORDER_SUBMISSION)
internal class LayoutRetailerMinimumOverrideCache @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    caffeineProvider: CaffeineProvider,
) {
    // This cache is invalidated when retailer events are consumed, so we don't need to worry about invalidating the cache
    // with a TTL. As a result we set a long TTL
    private val cache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(7),
        cacheName = "LayoutRetailerMinimumOverrideCache",
        keyTypeLiteral = typeLiteral(),
        valueTypeLiteral = typeLiteral(),
        batchLoadFunction = ::loadMinimumOverrides,
        maximumSize = 50_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.ORDER_SUBMISSION,
    )

    fun checkMinimumOverrideExists(
        searchRetailerToken: Token<RETAILER>,
    ): Boolean {
        return cache.get(searchRetailerToken) ?: false
    }

    private fun loadMinimumOverrides(
        searchRetailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, Boolean> {
        val orderMinimumOverrideCreatedAfter = clock.currentDateTime()
            .minusDays(settings.get(CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS))

        return transactor.callPrimaryReadOnly { session ->
            searchRetailerTokens.associateWith { retailerToken ->
                val orderMinimumOverride = OrderMinimumOverrideQueries.doesRetailerHaveOverrides(
                    session = session,
                    retailerToken = retailerToken,
                    createdAfter = orderMinimumOverrideCreatedAfter,
                )

                orderMinimumOverride
            }
        }
    }

    fun invalidate(retailerTokens: Set<Token<RETAILER>>) {
        cache.invalidateAll(retailerTokens)
    }
}
