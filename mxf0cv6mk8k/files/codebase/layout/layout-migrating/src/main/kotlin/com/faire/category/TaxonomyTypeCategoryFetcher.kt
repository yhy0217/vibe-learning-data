package com.faire.category

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class TaxonomyTypeCategoryFetcher @Inject internal constructor(
    private val dataLoader: DataLoader,
    caffeineProvider: CaffeineProvider,
) {
    // Cache of taxonomy type token to category names.
    private val taxonomyTypeTokenToCategoryNamesCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(1),
        cacheName = "TaxonomyTypeCategoryFetcher.taxonomyTypeTokenToCategoryNamesCache",
        valueTypeLiteral = object : TypeLiteral<List<String>>() {},
        maximumSize = 10_000L,
        batchLoadFunction = { taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>> ->
            val categories = dataLoader.getCategoryTreeNodesByTaxonomyTypeTokens(taxonomyTypeTokens)
                .mapValues { v -> v.value.map { it.englishDisplayName } }
            taxonomyTypeTokens.associateWith { (categories[it] ?: listOf()) }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.NAVIGATION_TREE_UX,
    )

    // Cache of taxonomy type token to C2 path identifiers.
    private val taxonomyTypeTokenToC2PathIdentifiersCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(1),
        cacheName = "TaxonomyTypeCategoryFetcher.taxonomyTypeTokenToC2PathIdentifiersCache",
        valueTypeLiteral = object : TypeLiteral<List<String>>() {},
        maximumSize = 10_000L,
        batchLoadFunction = { taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>> ->
            val categories = dataLoader.getCategoryTreeNodesByTaxonomyTypeTokens(taxonomyTypeTokens)
                .mapValues { entry ->
                    entry.value.mapNotNull { categoryTreeNode ->
                        if (categoryTreeNode.treeLevel == 2) {
                            categoryTreeNode.pathIdentifier
                        } else {
                            null
                        }
                    }
                }
            taxonomyTypeTokens.associateWith { (categories[it] ?: listOf()) }
        },
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.NAVIGATION_TREE_UX,
    )

    fun getCategoryDisplayNamesForTaxonomyTypeIds(
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        return taxonomyTypeTokenToCategoryNamesCache.getAll(taxonomyTypeTokens)
    }

    fun getC2PathIdentifiersForTaxonomyTypeTokens(
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        return taxonomyTypeTokenToC2PathIdentifiersCache.getAll(taxonomyTypeTokens)
    }

    interface DataLoader {
        data class CategoryTreeNodeData(
            val englishDisplayName: String,
            val pathIdentifier: String,
            val treeLevel: Int,
        )

        fun getCategoryTreeNodesByTaxonomyTypeTokens(
            taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        ): Map<Token<TAXONOMY_TYPE>, List<CategoryTreeNodeData>>
    }
}
