package com.faire.layout.logged_out.category_page

import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.persistence.Transactor
import com.faire.seo.support.AttributeNameAndProductTypePathUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Caches the slug → groupName mapping of product types linked to each C3 category path identifier.
 *
 * Mirrors the backend-side `CategoryProductTypeValidator` cache so the logged-out C3 → product-type
 * pills endpoint (high crawl traffic) doesn't hit the replica on every request.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutCategoryProductTypesLoader @Inject internal constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "LayoutCategoryProductTypesLoader.slugToGroupNameByPathIdentifier",
        expireAfter = Duration.ofDays(1L),
        valueTypeLiteral = typeLiteral<Map<String, String>>(),
        loader = ::loadProductTypeSlugToGroupNameByCategoryPathIdentifier,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    /**
     * Returns a map of kebab-case slug → canonical English groupName for all product types linked
     * to the given C3 [c3PathIdentifier]. Callers are responsible for only passing C3 path
     * identifiers — unknown or non-C3 inputs will produce an empty map but still pollute the cache
     * with one entry per unique input.
     */
    fun getSlugsToGroupNames(c3PathIdentifier: String): Map<String, String> {
        return cache.get(c3PathIdentifier)
    }

    private fun loadProductTypeSlugToGroupNameByCategoryPathIdentifier(
        pathIdentifiers: Set<String>,
    ): Map<String, Map<String, String>> {
        return transactor.callReplicaReadOnly { session ->
            pathIdentifiers.associateWith { pathIdentifier ->
                TaxonomyQueries.getTypesByCategoryPathIdentifiers(session, listOf(pathIdentifier))
                    .sortedBy { it.groupName }
                    .associate { AttributeNameAndProductTypePathUtils.toSlug(it.groupName).lowercase() to it.groupName }
            }
        }
    }
}
