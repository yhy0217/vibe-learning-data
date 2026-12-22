package com.faire.brand_page

import com.faire.brand.seams.BrandPageUniversalTermsEligibilityChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.universal_terms.InternalUniversalTermsFirstOrderEligibilityClient
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.BRAND_PAGE_HEADER))

private val CACHE_TTL: Duration = Duration.ofMinutes(15)

/**
 * Answers first-order universal-terms eligibility over the internal eligibility RPC, cached per retailer and brand so
 * the header calls the monolith at most once per pair per TTL. A failed call is not cached and counts as not
 * eligible, so the header renders without the universal-terms card instead of failing.
 */
@Singleton
internal class LayoutBrandPageUniversalTermsEligibilityChecker @Inject constructor(
    private val universalTermsFirstOrderEligibilityClient: InternalUniversalTermsFirstOrderEligibilityClient,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : BrandPageUniversalTermsEligibilityChecker {
    private data class EligibilityKey(val retailerToken: Token<RETAILER>, val brandToken: Token<BRAND>)

    private data class CachedEligibility(val isEligible: Boolean)

    private val cache: LoadingCacheClient<EligibilityKey, CachedEligibility> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "BrandPageUniversalTermsFirstOrderEligibility",
            expireAfter = CACHE_TTL,
            valueTypeLiteral = object : TypeLiteral<CachedEligibility>() {},
            loader = ::load,
            cacheSerializationPerformance = CacheSerializationPerformance.V2,
            productArea = ProductArea.BRAND_PAGE_HEADER,
        )

    override fun isUniversalTermsFirstOrderEligible(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return runCatching {
            cache.get(EligibilityKey(retailerToken, brandToken)).isEligible
        }.onFailure { e ->
            slowLogger.warn(
                key = "brand-page-universal-terms-first-order-eligibility-fetch-failed",
                throwable = e,
                messageSupplier = { "Failed to fetch Universal Terms first order eligibility" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
            )
        }.getOrDefault(false)
    }

    private fun load(keys: Set<EligibilityKey>): Map<EligibilityKey, CachedEligibility> {
        return keys.associateWith { key ->
            CachedEligibility(
                universalTermsFirstOrderEligibilityClient.isUniversalTermsFirstOrderEligible(
                    retailerToken = key.retailerToken,
                    brandToken = key.brandToken,
                ),
            )
        }
    }
}
