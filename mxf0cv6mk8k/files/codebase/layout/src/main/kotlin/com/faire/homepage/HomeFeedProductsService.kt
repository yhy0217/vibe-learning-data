package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedDedupExcludedMetric
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.HomeFeedConstants.HOME_FEED_RETRIEVAL_SIZE
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)

/**
 * Shared fetch path for the homepage feed's ranked products, extracted from the legacy feed
 * producers so both serving stacks read the same session cache.
 *
 * Pagination is fake: page 1 fetches up to [HOME_FEED_RETRIEVAL_SIZE] ranked products from search
 * and stores them in the session-keyed Redis cache, later pages slice that cache. The search
 * request intentionally carries no pagination: `maxNumResults` defines the ad-insertion window and
 * `clientPageSize` only controls search-side shuffle windows.
 */
@Singleton
internal class HomeFeedProductsService @Inject constructor(
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val homeFeedRpcProductCache: HomeFeedRpcProductCache,
    private val fallbackTokensProvider: HomeFeedFallbackTokensProvider,
    private val env: Env,
    private val impressionsRecorder: ImpressionsRecorder,
) {
    /**
     * Resolves the requestId shared by all batches of one feed session: page 1 mints a new one,
     * later pages reuse the id riding the session cache so recorded impression positions form a
     * single 1..N sequence per feed session.
     */
    fun resolveSharedRequestId(pageNumber: Int, userSessionToken: String): String {
        if (pageNumber == 1) return ImpressionsRecorder.generateRequestId()
        return homeFeedRpcProductCache.getHomeFeedProducts(userSessionToken)?.requestId ?: ImpressionsRecorder.generateRequestId()
    }

    /**
     * Returns the feed products for one page, or null when the feed has no content for it.
     * Only page 1 calls the search service; later pages are served from the session cache.
     */
    fun getProductsForPage(
        retailerToken: Token<RETAILER>,
        userSessionToken: String,
        requestId: String,
        pageNumber: Int,
        pageSize: Int,
        productsSearch: Result<FeedCachedResultsWithSettings?>,
        excludedProductTokens: Set<Token<PRODUCT>>,
    ): HomeFeedProductsPage? {
        val feedResultsAndSettings = getFeedProducts(
            retailerToken = retailerToken,
            userSessionToken = userSessionToken,
            requestId = requestId,
            pageNumber = pageNumber,
            productsSearch = productsSearch,
            excludedProductTokens = excludedProductTokens,
        ) ?: return null
        val cachedResults = feedResultsAndSettings.cachedResults ?: return null
        val startIndex = (pageNumber - 1) * pageSize
        if (startIndex >= cachedResults.rpcProducts.size) {
            return null
        }
        val endIndex = minOf(startIndex + pageSize, cachedResults.rpcProducts.size)
        val paginatedProducts = cachedResults.rpcProducts.subList(startIndex, endIndex).map { product ->
            product.copy(postSlottingCandidateSetId = cachedResults.postSlottingCandidateSetId)
        }

        val paginatedDebugInfo = getPaginatedDebugInfo(
            debugInfo = cachedResults.retrievalAndRankingDebugInfo,
            startIndex = startIndex,
            endIndex = endIndex,
        )

        return HomeFeedProductsPage(
            products = paginatedProducts,
            retrievalAndRankingDebugInfo = paginatedDebugInfo,
            requestId = cachedResults.requestId,
            settingsToAssignOnView = feedResultsAndSettings.settingsToAssignOnView,
        )
    }

    fun searchProducts(
        retailerToken: Token<RETAILER>,
        requestId: String,
        pageSize: Int,
        returnRetrievalAndRankingDebugInfo: Boolean,
        productContainerDefinition: ProductContainerDefinition?,
    ): FeedCachedResultsWithSettings {
        val productFeedSearchResponse = searchRecommendedProductsClient.getHomeFeedRecommendationsV2(
            retailerToken = retailerToken.id,
            requestId = requestId,
            maxNumResults = HOME_FEED_RETRIEVAL_SIZE,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            clientPageSize = pageSize,
            productContainerDefinition = productContainerDefinition,
        )
        return FeedCachedResultsWithSettings(
            cachedResults = homeFeedRpcProductCache.buildCachedResultsFromSearchResponse(
                rpcProducts = productFeedSearchResponse.rpcProducts,
                retrievalAndRankingDebugInfo = productFeedSearchResponse.retrievalAndRankingDebugInfo,
                requestId = productFeedSearchResponse.requestId,
                postSlottingCandidateSetId = productFeedSearchResponse.postSlottingCandidateSetId,
            ),
            settingsToAssignOnView = productFeedSearchResponse.settingsToAssignOnView,
        )
    }

    private fun getFeedProducts(
        retailerToken: Token<RETAILER>,
        userSessionToken: String,
        requestId: String,
        pageNumber: Int,
        productsSearch: Result<FeedCachedResultsWithSettings?>,
        excludedProductTokens: Set<Token<PRODUCT>>,
    ): FeedCachedResultsWithSettings? {
        if (pageNumber > 1) {
            val cachedResults = getHomeFeedProductsFromCache(userSessionToken)
            if (cachedResults.cachedResults == null) {
                logger.warn(
                    "Missing cached home feed content for retailer",
                    mapOf("retailerToken" to retailerToken.id, "pageNumber" to pageNumber),
                )
            }
            return cachedResults
        }

        val unfilteredSearchResults = productsSearch.getOrNull()
        val searchResults = unfilteredSearchResults?.let { excludeProducts(it, excludedProductTokens) }
        if (searchResults?.cachedResults != null && searchResults.cachedResults.rpcProducts.isNotEmpty()) {
            recordExcludedCount(unfilteredSearchResults, searchResults)
            cacheResults(searchResults, userSessionToken)
            return searchResults
        }

        val response = searchResults ?: getHomeFeedProductsFromCache(userSessionToken)
        if (response.cachedResults == null || response.cachedResults.rpcProducts.isEmpty()) {
            // Only log in production where empty search results are unexpected
            if (env.isProduction) {
                logger.error(
                    "Did not receive home feed content from search, attempting fallback",
                    mapOf("retailerToken" to retailerToken.id, "pageNumber" to pageNumber),
                )
            }
            val unfilteredFallbackResults = getFallbackProducts(retailerToken, requestId)
            val fallbackResults = unfilteredFallbackResults?.let { excludeProducts(it, excludedProductTokens) }
            if (fallbackResults != null) {
                recordExcludedCount(unfilteredFallbackResults, fallbackResults)
                cacheResults(fallbackResults, userSessionToken)
            }
            return fallbackResults
        }

        return response
    }

    private fun recordExcludedCount(unfiltered: FeedCachedResultsWithSettings, served: FeedCachedResultsWithSettings) {
        val removed = unfiltered.productCount() - served.productCount()
        if (removed > 0) CriticalRestocksFeedDedupExcludedMetric.record(removed)
    }

    private fun FeedCachedResultsWithSettings.productCount(): Int = cachedResults?.rpcProducts?.size ?: 0

    private fun excludeProducts(
        results: FeedCachedResultsWithSettings,
        productTokens: Set<Token<PRODUCT>>,
    ): FeedCachedResultsWithSettings {
        val cachedResults = results.cachedResults ?: return results
        if (productTokens.isEmpty()) return results

        val products = cachedResults.rpcProducts
        val keptIndices = products.indices.filter { products[it].token !in productTokens }
        return results.copy(
            cachedResults = cachedResults.copy(
                rpcProducts = keptIndices.map { products[it] },
                retrievalAndRankingDebugInfo = cachedResults.retrievalAndRankingDebugInfo?.let {
                    keepDebugInfoAt(it, keptIndices)
                },
            ),
        )
    }

    private fun keepDebugInfoAt(
        debugInfo: RetrievalAndRankingDebugInfo,
        indices: List<Int>,
    ): RetrievalAndRankingDebugInfo {
        val retrievalDebugInfo = debugInfo.retrievalDebugInfo?.let { retrieval ->
            retrieval.copy(orderedSourcesInfo = indices.mapNotNull { retrieval.orderedSourcesInfo.getOrNull(it) })
        }
        return debugInfo.copy(
            retrievalDebugInfo = retrievalDebugInfo,
            rankingDebugInfoForProducts = indices.mapNotNull { debugInfo.rankingDebugInfoForProducts.getOrNull(it) },
        )
    }

    private fun cacheResults(
        results: FeedCachedResultsWithSettings,
        sessionToken: String,
    ) {
        if (results.cachedResults != null) {
            homeFeedRpcProductCache.storeHomeFeedProducts(results.cachedResults, sessionToken)
        }
    }

    /**
     * Returns fallback products from the global best sellers list when search service
     * returns empty results. This ensures the home feed always shows something rather
     * than an empty grid.
     *
     * The best sellers list is a periodically-refreshed S3 snapshot, so entries can go stale
     * (deleted, unpublished, or no longer for sale) between refreshes. [HomeFeedFallbackTokensProvider]
     * validates them once for all retailers, so a stale entry rarely silently shrinks a page later
     * in tile enrichment and a burst of fallback requests does not hit the products cache.
     */
    private fun getFallbackProducts(
        retailerToken: Token<RETAILER>,
        requestId: String,
    ): FeedCachedResultsWithSettings? {
        val fallbackTokens = fallbackTokensProvider.getEligibleTokens()
            .shuffled()
            .take(HOME_FEED_RETRIEVAL_SIZE)

        // Since these are not coming from search, we have to generate their impression IDs here
        val fallbackTokensByImpressionId = fallbackTokens.associateBy { impressionsRecorder.generateImpressionId() }

        if (fallbackTokens.isEmpty()) {
            logger.error(
                "Fallback best sellers list is empty",
                mapOf("retailerToken" to retailerToken.id),
            )
            return null
        }

        return FeedCachedResultsWithSettings(
            cachedResults = homeFeedRpcProductCache.buildCachedResultsFromFallbackTokens(
                fallbackTokensByImpressionId = fallbackTokensByImpressionId,
                requestId = requestId,
            ),
        )
    }

    private fun getPaginatedDebugInfo(
        debugInfo: RetrievalAndRankingDebugInfo?,
        startIndex: Int,
        endIndex: Int,
    ): RetrievalAndRankingDebugInfo? {
        if (debugInfo == null) return null

        val paginatedRetrievalDebugInfo = debugInfo.retrievalDebugInfo?.let { retrievalDebugInfo ->
            val orderedSourcesInfo = retrievalDebugInfo.orderedSourcesInfo
            if (orderedSourcesInfo.isNotEmpty() && startIndex < orderedSourcesInfo.size) {
                val safeEndIndex = minOf(endIndex, orderedSourcesInfo.size)
                retrievalDebugInfo.copy(orderedSourcesInfo = orderedSourcesInfo.subList(startIndex, safeEndIndex))
            } else {
                retrievalDebugInfo.copy(orderedSourcesInfo = listOf())
            }
        }

        val rankingDebugInfoForProducts = debugInfo.rankingDebugInfoForProducts
        val paginatedRankingDebugInfoForProducts = if (
            rankingDebugInfoForProducts.isNotEmpty() && startIndex < rankingDebugInfoForProducts.size
        ) {
            val safeEndIndex = minOf(endIndex, rankingDebugInfoForProducts.size)
            rankingDebugInfoForProducts.subList(startIndex, safeEndIndex)
        } else {
            listOf()
        }

        return debugInfo.copy(
            retrievalDebugInfo = paginatedRetrievalDebugInfo,
            rankingDebugInfoForProducts = paginatedRankingDebugInfoForProducts,
        )
    }

    private fun getHomeFeedProductsFromCache(sessionToken: String): FeedCachedResultsWithSettings {
        return FeedCachedResultsWithSettings(
            cachedResults = homeFeedRpcProductCache.getHomeFeedProducts(sessionToken),
        )
    }

    data class FeedCachedResultsWithSettings(
        val cachedResults: HomeFeedRpcProductCache.HomeFeedRpcProductCachedResults?,
        val settingsToAssignOnView: List<String> = listOf(),
    )

    /**
     * One page of feed products together with the session-shared [requestId] and the
     * search-assigned settings that must ride along to the first rendered tile.
     */
    data class HomeFeedProductsPage(
        val products: List<ProductForEnrichment>,
        val retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        val requestId: String,
        val settingsToAssignOnView: List<String> = listOf(),
    )
}
