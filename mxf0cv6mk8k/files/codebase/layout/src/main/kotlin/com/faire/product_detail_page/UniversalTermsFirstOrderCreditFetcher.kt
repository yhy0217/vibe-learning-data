package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.universal_terms.InternalUniversalTermsFirstOrderEligibilityClient
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val CACHE_TTL: Duration = Duration.ofMinutes(15)

/**
 * Caches, per retailer, the Universal Terms first-order credit the monolith reports, so the product page calls the
 * monolith at most once per retailer per TTL rather than once per product viewed. A failed or timed-out call throws
 * out of the loader, so it is not cached and the next request retries.
 */
@Singleton
internal class UniversalTermsFirstOrderCreditFetcher @Inject constructor(
    private val universalTermsFirstOrderEligibilityClient: InternalUniversalTermsFirstOrderEligibilityClient,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private data class CachedCredit(val availableCredit: FaireMoney?)

    private val cache: LoadingCacheClient<Token<RETAILER>, CachedCredit> = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "PdpUniversalTermsFirstOrderCredit",
        expireAfter = CACHE_TTL,
        valueTypeLiteral = object : TypeLiteral<CachedCredit>() {},
        loader = ::load,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.PRODUCT_PAGE,
    )

    /** Returns the retailer's available credit, or null when the retailer is not in treatment or has none. */
    fun getAvailableCredit(retailerToken: Token<RETAILER>): FaireMoney? = cache.get(retailerToken).availableCredit

    private fun load(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, CachedCredit> {
        return retailerTokens.associateWith { retailerToken ->
            // TODO: replicate the retailer's Universal Terms treatment and credit into Layout if the experiment
            //  succeeds, and drop this monolith call.
            CachedCredit(universalTermsFirstOrderEligibilityClient.getUniversalTermsFirstOrderCredit(retailerToken))
        }
    }
}
