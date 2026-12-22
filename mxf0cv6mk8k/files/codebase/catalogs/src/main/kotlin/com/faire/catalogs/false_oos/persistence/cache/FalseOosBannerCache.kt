package com.faire.catalogs.false_oos.persistence.cache

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val FALSE_OOS_BANNER_CACHE_NAME = "FalseOosBanner.brandShouldShowBannerCache"

/**
 * Redis-backed cache of "should we show the false-OOS banner for this brand right now?".
 *
 * The eligibility logic that populates this cache (excluded options, suppression window, etc.) lives
 * in the banner read path; this cache exists only so that write boundaries — `FalseOosExclusionService`
 * upsert and delete — have a single, well-named seam to invalidate from.
 */
@Singleton
internal class FalseOosBannerCache @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache = redisOnlyCacheProvider.getRedisCache<Token<BRAND>, Boolean>(
        cacheName = FALSE_OOS_BANNER_CACHE_NAME,
        expireMillis = Duration.ofHours(6L).toMillis(),
        valueTypeLiteral = typeLiteral<Boolean>(),
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
    )

    fun invalidate(brandToken: Token<BRAND>) {
        cache.delete(brandToken)
    }

    fun invalidateAll(brandTokens: Collection<Token<BRAND>>) {
        val keys = brandTokens.toSet().toList()
        if (keys.isEmpty()) return
        cache.deleteAsync(keys)
    }
}
