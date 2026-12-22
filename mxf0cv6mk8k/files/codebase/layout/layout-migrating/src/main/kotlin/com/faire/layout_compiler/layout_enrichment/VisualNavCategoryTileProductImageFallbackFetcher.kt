package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryTree
import com.faire.common.RetailerToken
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.selectProductPrimaryImage
import com.faire.proto.data.Image
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

// Fetched in bulk and deduped by brand so that a front/back tile pair doesn't show the same brand twice.
private const val IMAGES_PER_CATEGORY = 2
private const val SEARCH_PAGE_SIZE = 5L

private val logger = Logger.getLogger(ProductArea.BROWSE_INFRASTRUCTURE)
private val slowLogger = SlowLogger(logger)
private const val SEARCH_FAILURE_LOG_KEY = "visual-nav-category-tile-fallback-search-failed"

/**
 * Falls back to real product images, retrieved via search, when a visual nav category tile has no curated
 * image of its own. Visual nav tiles can show two images (front/back), so several candidate products are
 * fetched and deduped by brand, so that the front and back images don't end up showing the same product.
 *
 * Backed by a loading cache so that concurrent misses for the same category are coalesced into a single
 * search RPC instead of each caller (e.g. the front and back tile image lookups) issuing its own request.
 */
@Singleton
@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class VisualNavCategoryTileProductImageFallbackFetcher @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val catNavClient: ProductsCatNavClient,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
) {
    private val categoryProductImagesCache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "VisualNavCategoryTileProductImagesCache",
        expireAfter = Duration.ofHours(4),
        valueTypeLiteral = typeLiteral<CategoryFallbackImages>(),
        compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
        loader = ::loadImages,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.BROWSE_INFRASTRUCTURE,
    )

    fun getFallbackFrontImage(categoryPathIdentifier: String, navigationTree: CategoryTree): Image? =
        getImages(categoryPathIdentifier, navigationTree)?.front

    fun getFallbackBackImage(categoryPathIdentifier: String, navigationTree: CategoryTree): Image? =
        getImages(categoryPathIdentifier, navigationTree)?.back

    /**
     * A failed search is not cached: letting the exception propagate out of [loadImages] keeps the loading
     * cache from writing an entry for this key, so the next lookup retries instead of being stuck with an
     * empty result for the cache's full TTL.
     */
    private fun getImages(categoryPathIdentifier: String, navigationTree: CategoryTree): CategoryFallbackImages? {
        // Search returns nothing for a category the user can't access, and that empty result would be cached.
        if (!navigationTree.hasPathIdentifier(categoryPathIdentifier)) return null

        return try {
            categoryProductImagesCache.getAll(listOf(categoryPathIdentifier)).getValue(categoryPathIdentifier)
        } catch (ex: Exception) {
            slowLogger.warn(
                SEARCH_FAILURE_LOG_KEY,
                ex,
                { "Failed to search products for visual nav category tile image fallback" },
            ) {
                CustomLogDetails.metadata("categoryPathIdentifier" to categoryPathIdentifier)
            }
            null
        }
    }

    private fun loadImages(categoryPathIdentifiers: Set<String>): Map<String, CategoryFallbackImages> {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        return categoryPathIdentifiers.associateWith { categoryPathIdentifier ->
            val productTokens = catNavClient.search(
                categoryPathIdentifier = categoryPathIdentifier,
                retailerToken = retailerToken,
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = SEARCH_PAGE_SIZE),
            ).productTokens

            val layoutProductsByToken = layoutEntitiesProvider.getLayoutProductsByToken(productTokens)

            val images = productTokens.mapNotNull { layoutProductsByToken[it] }
                .mapNotNull { product -> product.selectProductPrimaryImage()?.let { product.brandToken to it } }
                .distinctBy { (brandToken, _) -> brandToken }
                .map { (_, image) -> image }
                .take(IMAGES_PER_CATEGORY)

            CategoryFallbackImages(front = images.getOrNull(0), back = images.getOrNull(1))
        }
    }

    private data class CategoryFallbackImages(val front: Image? = null, val back: Image? = null)
}
