package com.faire.layout.taxonomy

import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.category.TaxonomyTypeCategoryNameFetcher
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class LayoutTaxonomyTypeCategoryNameFetcher @Inject constructor(
    private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
    private val dataLoader: TaxonomyTypeCategoryFetcher.DataLoader,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : TaxonomyTypeCategoryNameFetcher {
    private val categoryPathIdentifiersCache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "LayoutTaxonomyTypeCategoryNameFetcher.categoryPathIdentifiers",
        expireAfter = Duration.ofHours(1),
        valueTypeLiteral = typeLiteral<List<String>>(),
        loader = ::loadCategoryPathIdentifiers,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.NAVIGATION_TREE_UX,
    )

    override fun getCategoryDisplayNamesForTaxonomyTypeIds(
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        return taxonomyTypeCategoryFetcher.getCategoryDisplayNamesForTaxonomyTypeIds(taxonomyTypeTokens)
    }

    override fun getCategoryPathIdentifiers(taxonomyTypeTokens: Collection<String>): Map<String, List<String>> {
        if (taxonomyTypeTokens.isEmpty()) {
            return mapOf()
        }

        val tokens = taxonomyTypeTokens.mapToSet { it.toToken<TAXONOMY_TYPE>() }
        return buildMap {
            for ((token, pathIdentifiers) in categoryPathIdentifiersCache.getAll(tokens)) {
                if (pathIdentifiers.isNotEmpty()) {
                    put(token.id, pathIdentifiers)
                }
            }
        }
    }

    fun invalidateCategoryPathIdentifiers(taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>) {
        if (taxonomyTypeTokens.isEmpty()) {
            return
        }

        categoryPathIdentifiersCache.deleteAllAsync(taxonomyTypeTokens.distinct()).join()
    }

    private fun loadCategoryPathIdentifiers(
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        val nodesByToken = dataLoader.getCategoryTreeNodesByTaxonomyTypeTokens(taxonomyTypeTokens)
        return taxonomyTypeTokens.associateWith { token ->
            nodesByToken[token]?.map { it.pathIdentifier }.orEmpty()
        }
    }
}
