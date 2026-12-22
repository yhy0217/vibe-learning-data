package com.faire.layout.browse_landing_page

import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.Category
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.categories.RetailerCategoryEmbeddingScorer
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.StyleQuizStoreTypeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SCORING_FAILED_LOG_KEY = "browse-tab-category-scoring-failed"

private val logger = Logger.getLogger(ProductArea.NAVIGATION_TREE_UX)
private val slowLogger = SlowLogger(logger)

/**
 * Stateless singleton that creates a per-request batch ranker for browse-tab C1 and C2 categories.
 * Evaluates V2 embedding availability, fetches the retailer's style-quiz store type, and scores
 * all visible C1 and rankable C2 categories in a single batched inference request instead of
 * per-C1 sequential calls. If scoring throws, categories keep their retrieval order, matching
 * `FirstPassScorerWithFallback` on the per-C1 path.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabCategoryBatchRanker @Inject internal constructor(
    private val retailerRecommendedCategoryResolver: RetailerRecommendedCategoryResolver,
    private val retailerCategoryEmbeddingScorer: RetailerCategoryEmbeddingScorer,
    private val styleQuizStoreTypeFetcher: StyleQuizStoreTypeFetcher,
    private val retailerStoreTypeFetcher: RetailerStoreTypeFetcher,
    private val categoryRecommendationHelper: CategoryRecommendationHelper,
) {
    fun createRequestRanker(
        retailer: RecommenderRetailer,
        candidateCategories: Collection<Category>,
    ): RequestCategoryRanker {
        if (candidateCategories.isEmpty()) {
            return RequestCategoryRanker.RetrievalOrder
        }

        val isEmbeddingAvailable = retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(
            retailerToken = retailer.token,
            retailerCountry = retailer.country,
        )
        if (!isEmbeddingAvailable) {
            return RequestCategoryRanker.Fallback(
                retailer = retailer,
                retailerStoreTypeFetcher = retailerStoreTypeFetcher,
                categoryRecommendationHelper = categoryRecommendationHelper,
            )
        }

        val uniquePathIdentifiers = candidateCategories
            .asSequence()
            .mapNotNull { it.pathIdentifier }
            .distinct()
            .toList()
        if (uniquePathIdentifiers.isEmpty()) {
            return RequestCategoryRanker.EmbeddingScored(mapOf())
        }

        val storeType = styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailer.token)
        val scores = try {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailer.token,
                country = retailer.country,
                storeType = storeType,
                requestId = ImpressionsRecorder.generateRequestId(),
                pathIdentifiers = uniquePathIdentifiers,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = SCORING_FAILED_LOG_KEY,
                throwable = e,
                messageSupplier = { "Error scoring browse-tab categories, falling back to retrieval order" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailer.token.id) },
            )
            return RequestCategoryRanker.RetrievalOrder
        }
        return RequestCategoryRanker.EmbeddingScored(uniquePathIdentifiers.zip(scores).toMap())
    }
}

internal sealed interface RequestCategoryRanker {
    fun rankC1s(categories: List<Category>): List<Category>
    fun rankC2s(categories: List<Category>, maxCategories: Int): List<Category>

    data object RetrievalOrder : RequestCategoryRanker {
        override fun rankC1s(categories: List<Category>): List<Category> = categories
        override fun rankC2s(categories: List<Category>, maxCategories: Int): List<Category> {
            return categories.take(maxCategories)
        }
    }

    class Fallback(
        private val retailer: RecommenderRetailer,
        private val retailerStoreTypeFetcher: RetailerStoreTypeFetcher,
        private val categoryRecommendationHelper: CategoryRecommendationHelper,
    ) : RequestCategoryRanker {
        override fun rankC1s(categories: List<Category>): List<Category> {
            if (categories.isEmpty()) return categories
            val storeType = retailerStoreTypeFetcher.getStoreType(retailer.token)
                ?: CategoryGmvByStoreTypeProvider.DEFAULT_STORE_TYPE
            val gmvByPathIdentifier = categoryRecommendationHelper.getTopCategoriesByStoreType(storeType)
            if (gmvByPathIdentifier.isEmpty()) return categories
            return categories.sortedByDescending { gmvByPathIdentifier[it.pathIdentifier] ?: 0L }
        }

        override fun rankC2s(categories: List<Category>, maxCategories: Int): List<Category> {
            return categories.take(maxCategories)
        }
    }

    class EmbeddingScored(
        private val scoreByPathIdentifier: Map<String, Double>,
    ) : RequestCategoryRanker {
        override fun rankC1s(categories: List<Category>): List<Category> {
            return rankByScore(categories, maxCategories = categories.size)
        }

        override fun rankC2s(categories: List<Category>, maxCategories: Int): List<Category> {
            return rankByScore(categories, maxCategories = maxCategories)
        }

        private fun rankByScore(categories: List<Category>, maxCategories: Int): List<Category> {
            if (categories.isEmpty()) return categories
            return categories
                .sortedWith(
                    compareBy<Category> { scoreByPathIdentifier[it.pathIdentifier] }
                        .thenBy { it.pathIdentifier },
                )
                .asReversed()
                .take(maxCategories)
        }
    }
}
