package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailers.RetailerMilestoneDataLoader.RetailerMilestoneData
import com.faire.persistence.Transactor
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.google.inject.TypeLiteral
import java.time.Duration

/**
 * A [RetailerMilestoneDataLoader] that caches the retailer milestone data.
 */
abstract class CachedRetailerMilestoneDataLoader constructor(
    val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : RetailerMilestoneDataLoader {
    val eligibleMilestones = LayoutMilestones.ALLOWED_MILESTONES

    private val layoutMilestonesForRetailerCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(1L),
        cacheName = "layoutMilestonesForRetailerCacheV2",
        valueTypeLiteral = object : TypeLiteral<Set<RetailerMilestoneData>>() {},
        batchLoadFunction = ::getLayoutMilestonesForRetailers,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.MILESTONES,
    )

    override fun hasRetailerMilestone(retailerToken: Token<RETAILER>, milestone: RetailerMilestone): Boolean {
        return layoutMilestonesForRetailerCache[retailerToken]?.any { it.retailerMilestone == milestone } ?: false
    }

    override fun getRetailerMilestone(
        retailerToken: Token<RETAILER>,
        milestone: RetailerMilestone,
    ): RetailerMilestoneData? {
        return layoutMilestonesForRetailerCache[retailerToken]?.find { it.retailerMilestone == milestone }
    }

    fun invalidateCache(retailerTokens: Set<Token<RETAILER>>) {
        layoutMilestonesForRetailerCache.invalidateAll(retailerTokens)
    }

    protected abstract fun getLayoutMilestonesForRetailers(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, Set<RetailerMilestoneData>>
}
