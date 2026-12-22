package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.enrichment.products.SearchContainerVerticalImageChecker.Container
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.ProductForEnrichment
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchPageTileData.ContainerName.BRAND_SEARCH
import com.faire.search.SearchPageTileData.ContainerName.IRRELEVANT_CAROUSEL
import com.faire.search.SearchPageTileData.ContainerName.MAIN_SEARCH
import com.faire.search.SearchPageTileData.ContainerName.TOP_PICKS
import com.google.common.hash.Hashing
import java.util.Base64
import com.faire.proto.data.RpcProduct as RpcProductProto

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

/**
 * Abstraction for search page tile data that provides a unified interface for enriching
 * and distributing product tiles across different containers.
 *
 * This sealed class allows different search page implementations (e.g., product search, find similar page)
 * to define their own container structures while sharing
 * the same enrichment pipeline in [SearchPageProductEnricher].
 *
 * Implementations define:
 * - Which products to enrich via [getAllProducts]
 * - How to group products by badge request scope via [getProductsByRenderingConfig]
 * - How to distribute enriched tiles into containers via [getEnrichedDataByContainer]
 * - How to apply page-specific tile customizations via [applyTileCustomizations]
 *
 * @see ProductSearchPageTileData for the standard product search implementation
 */
sealed class SearchPageTileData {

    /**
     * Context used for tile enrichment
     */
    abstract val searchPageTileEnrichmentContext: SearchPageTileEnrichmentContext

    /**
     * Returns all products that should be enriched, de-duplicated by impression ID.
     * The returned products will be passed to [LayoutRpcLeanProductTileAdapter.toLeanProductTiles].
     */
    abstract fun getAllProducts(): List<ProductForEnrichment>

    /**
     * Groups product tokens by [LegacyRenderingConfig] for badge computation.
     *
     * Different scopes affect how badges are computed:
     * - [LegacyRenderingConfig.DISCOVER]: Products shown in discovery contexts
     * - [LegacyRenderingConfig.EVALUATE]: Products shown in evaluation contexts
     */
    abstract fun getProductsByRenderingConfig(): Map<LegacyRenderingConfig, List<Token<TokenType.PRODUCT>>>

    /**
     * Distributes enriched product tiles and brands into their respective containers.
     *
     * This method is called after [LayoutRpcLeanProductTileAdapter.toLeanProductTiles] enriches
     * the products. It maps the enriched tiles back to the original container structure
     * (e.g., main search grid, irrelevant carousel, brand search).
     */
    abstract fun getEnrichedDataByContainer(leanProductTilesWithBrands: LeanProductTilesWithBrands): EnrichedDataByContainer

    /**
     * Applies page-specific customizations to product tiles.
     *
     * This includes:
     * - Container-specific styles (grid vs carousel surfaces)
     * - Page-specific metadata (e.g., find similar metadata for product search pages)
     *
     * @param containerStyleApplier Applier for container-specific styles
     * @param enrichedData The enriched data to customize
     * @param findSimilarContext Context for find similar metadata, or null to skip
     */
    abstract fun applyTileCustomizations(
        containerStyleApplier: ProductTileContainerStyleApplier,
        enrichedData: EnrichedDataByContainer,
    ): EnrichedDataByContainer

    /**
     * Generates a cache key for vertical tiles calculation.
     *
     * Each page type provides its own cache key based on its request type:
     * - Product search uses [QueryProductsRequest]
     * - Find similar uses [GetSimilarProductsRequest]
     *
     * @param retailerOrSessionToken The retailer token or session token for cache isolation
     * @return A cache key string, or null if vertical tiles should be skipped
     */
    abstract fun getVerticalTilesCacheKey(retailerOrSessionToken: String): String?

    /**
     * Impression IDs used to decide whether the search container should show vertical tiles.
     * Brand-search carousel impressions take precedence when present, then top picks, then the main grid.
     * Irrelevance, reorder, and in-cart carousels are never included.
     */
    abstract fun getVerticalTilesThresholdProducts(): VerticalTilesThresholdProducts

    abstract fun getContainerByImpressionId(): Map<String, ProductSurfaceContainer>

    data class VerticalTilesThresholdProducts(
        val productTokensByImpressionId: Map<String, Token<PRODUCT>>,
        val container: Container,
    )

    data class SearchPageTileEnrichmentContext(
        val retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
        val sessionData: SessionData?,
        val pageNumber: Long,
        val suggestedBrandToken: String? = null,
        val requestInformation: RequestInformation? = null,
        /**
         * When true, clears findSimilarProductsMetadata from product tiles (find-similar action disabled).
         * When false, leaves metadata as-is.
         */
        val disableFindSimilarAction: Boolean = false,
        val predeterminedShowVerticalTiles: Boolean? = null,
    )

    /**
     * Container for enriched product tiles and brands organized by [ContainerName].
     *
     * @property leanProductTileByContainer Product tiles grouped by container
     * @property brandByContainer Brand information grouped by container, keyed by brand token
     */
    data class EnrichedDataByContainer(
        val leanProductTileByContainer: Map<ContainerName, List<LeanProductTile>>,
        val brandByContainer: Map<ContainerName, Map<Token<BRAND>, LeanProductTile.Brand>>,
    ) {
        fun showsVerticalTiles(containerName: ContainerName): Boolean {
            return leanProductTileByContainer[containerName].orEmpty().any {
                it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT
            }
        }
    }

    /**
     * Identifies different container sections on a search page.
     *
     * Each container represents a distinct UI section that displays products differently:
     * - [TOP_PICKS]: Grid of top pick products shown above the primary grid
     * - [MAIN_SEARCH]: The primary product grid
     * - [IRRELEVANT_CAROUSEL]: Carousel showing less relevant but potentially interesting products
     * - [BRAND_SEARCH]: Products from a suggested brand
     */
    enum class ContainerName {
        MAIN_SEARCH,
        IRRELEVANT_CAROUSEL,
        BRAND_SEARCH,
        TOP_PICKS,
    }

    /**
     * Distributes items into containers based on a key extracted from each item.
     *
     * Items are matched to containers by comparing their extracted key against each container's
     * key list. An item can appear in multiple containers if its key appears in multiple lists.
     * The resulting lists preserve the original order defined by each container's key list.
     *
     * @param T The type of items being distributed
     * @param K The type of key used for matching
     * @param containers Map of container names to lists of keys that belong in each container
     * @param items The items to distribute
     * @param keyExtractor Function to extract the matching key from an item
     * @return Map of container names to lists of items that matched each container
     */
    protected fun <T, K> distributeItemsToContainers(
        containers: Map<ContainerName, List<K>>,
        items: Iterable<T>,
        keyExtractor: (T) -> K?,
    ): Map<ContainerName, List<T>> {
        val containerLists = containers.keys.associateWith { mutableListOf<T>() }

        for (item in items) {
            val key = keyExtractor(item)
            for ((containerName, keySet) in containers) {
                if (key in keySet) {
                    containerLists.getValue(containerName).add(item)
                }
            }
        }

        // Sort by original order using indexOf on the Set
        return containerLists.mapValues { (containerName, list) ->
            val keySet = containers[containerName]
            list.sortedBy { item ->
                val key = keyExtractor(item)!!
                keySet!!.indexOf(key)
            }
        }
    }

    /**
     * Implementation of [SearchPageTileData] for standard product search results.
     *
     * This implementation handles the typical product search page structure with:
     * - Main search grid products
     * - Irrelevant but potentially interesting products
     * - Brand-related products for suggested brands
     */
    class ProductSearchPageTileData(
        private val gridProducts: List<RpcProductProto>,
        private val irrelevantProductList: List<RpcProductProto>,
        private val brandRelatedProducts: List<RpcProductProto>,
        override val searchPageTileEnrichmentContext: SearchPageTileEnrichmentContext,
        private val mainGridRenderingConfig: LegacyRenderingConfig,
        private val verticalTilesCacheKey: String?,
        private val mainContainer: ProductSurfaceContainer =
            ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
        private val topPicksProductList: List<RpcProductProto> = listOf(),
    ) : SearchPageTileData() {
        constructor(
            searchProductsRpcSduiResponse: SearchProductsRpcSduiResponse,
            searchPageTileEnrichmentContext: SearchPageTileEnrichmentContext,
            mainGridRenderingConfig: LegacyRenderingConfig,
            verticalTilesCacheKey: String?,
            mainContainer: ProductSurfaceContainer =
                ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
        ) : this(
            gridProducts = searchProductsRpcSduiResponse.gridProducts,
            irrelevantProductList = searchProductsRpcSduiResponse.irrelevantProducts,
            brandRelatedProducts = searchProductsRpcSduiResponse.brandRelatedProducts,
            searchPageTileEnrichmentContext = searchPageTileEnrichmentContext,
            mainGridRenderingConfig = mainGridRenderingConfig,
            verticalTilesCacheKey = verticalTilesCacheKey,
            mainContainer = mainContainer,
        )

        private val topPicksProducts = topPicksProductList.asSequence()
        private val mainProducts = gridProducts.asSequence()
        private val irrelevantProducts = irrelevantProductList.asSequence()
        private val brandSearchProducts = brandRelatedProducts.asSequence()

        override fun getAllProducts(): List<ProductForEnrichment> {
            val byContainer = linkedMapOf(
                ContainerName.TOP_PICKS to topPicksProducts.map { ProductForEnrichment.fromProto(it) }.toList(),
                ContainerName.MAIN_SEARCH to mainProducts.map { ProductForEnrichment.fromProto(it) }.toList(),
                ContainerName.IRRELEVANT_CAROUSEL to irrelevantProducts.map { ProductForEnrichment.fromProto(it) }.toList(),
                ContainerName.BRAND_SEARCH to brandSearchProducts.map { ProductForEnrichment.fromProto(it) }.toList(),
            )
            val products = byContainer.values.flatten()

            val impressionIds = products.mapNotNull { it.impressionId }
            if (impressionIds.distinct().size < impressionIds.size) {
                logDuplicateImpressionIds(byContainer)
            }

            return products.distinctBy { it.impressionId }
        }

        private fun logDuplicateImpressionIds(byContainer: Map<ContainerName, List<ProductForEnrichment>>) {
            val containerNamesByImpressionId = byContainer.entries
                .flatMap { (containerName, products) ->
                    products.mapNotNull { it.impressionId }.map { it to containerName }
                }
                .groupBy({ it.first }, { it.second })
                .filterValues { it.size > 1 }

            for ((impressionId, containerNames) in containerNamesByImpressionId) {
                logger.error(
                    "Duplicate impression ID in search page products",
                    CustomLogDetails.metadata(
                        "impressionId" to impressionId,
                        "duplicateCount" to containerNames.size,
                        "containerNames" to containerNames.distinct().map { it.name },
                    ),
                )
            }
        }

        override fun getProductsByRenderingConfig(): Map<LegacyRenderingConfig, List<Token<PRODUCT>>> {
            return mapOf(
                // Main grid products must precede carousel products so that isFirstInScope marks a main-grid tile
                // as the first DISCOVER tile.
                mainGridRenderingConfig to (topPicksProducts + mainProducts + irrelevantProducts)
                    .map { it.token!!.toToken<PRODUCT>() }
                    .distinct()
                    .toList(),
                LegacyRenderingConfig.EVALUATE to brandSearchProducts.map { it.token!!.toToken<PRODUCT>() }.toList(),
            )
        }

        override fun getVerticalTilesCacheKey(retailerOrSessionToken: String): String? {
            val key = verticalTilesCacheKey ?: return null
            val encoder = Base64.getEncoder()
            return encoder.encodeToString(retailerOrSessionToken.toByteArray()) +
                encoder.encodeToString(key.toByteArray())
        }

        override fun getVerticalTilesThresholdProducts(): VerticalTilesThresholdProducts {
            val brandProductsByImpressionId = brandSearchProducts.productTokensByImpressionId()
            if (brandProductsByImpressionId.isNotEmpty()) {
                return VerticalTilesThresholdProducts(
                    productTokensByImpressionId = brandProductsByImpressionId,
                    container = Container.BRAND,
                )
            }
            val topPicksProductsByImpressionId = topPicksProducts.productTokensByImpressionId()
            if (topPicksProductsByImpressionId.isNotEmpty()) {
                return VerticalTilesThresholdProducts(
                    productTokensByImpressionId = topPicksProductsByImpressionId,
                    container = Container.TOP_PICKS,
                )
            }
            return VerticalTilesThresholdProducts(
                productTokensByImpressionId = mainProducts.productTokensByImpressionId(),
                container = Container.MAIN,
            )
        }

        override fun getContainerByImpressionId(): Map<String, ProductSurfaceContainer> {
            return buildMap {
                for (product in topPicksProducts) {
                    val impressionId = product.productCandidateId ?: continue
                    putIfAbsent(
                        impressionId,
                        ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
                    )
                }
                for (product in mainProducts) {
                    val impressionId = product.productCandidateId ?: continue
                    putIfAbsent(
                        impressionId,
                        mainContainer,
                    )
                }
                for (product in irrelevantProducts) {
                    val impressionId = product.productCandidateId ?: continue
                    putIfAbsent(
                        impressionId,
                        ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL,
                    )
                }
                for (product in brandSearchProducts) {
                    val impressionId = product.productCandidateId ?: continue
                    putIfAbsent(
                        impressionId,
                        ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS,
                    )
                }
            }
        }

        companion object {
            internal fun from(
                pageData: ProductSearchSduiResponseData,
                searchPageTileEnrichmentContext: SearchPageTileEnrichmentContext,
                mainGridRenderingConfig: LegacyRenderingConfig,
                verticalTilesCacheKey: String?,
            ): ProductSearchPageTileData {
                return ProductSearchPageTileData(
                    gridProducts = pageData.gridProducts,
                    irrelevantProductList = pageData.irrelevantProducts,
                    brandRelatedProducts = pageData.brandRelatedProducts,
                    searchPageTileEnrichmentContext = searchPageTileEnrichmentContext,
                    mainGridRenderingConfig = mainGridRenderingConfig,
                    verticalTilesCacheKey = verticalTilesCacheKey,
                    topPicksProductList = pageData.topPicksProducts,
                )
            }

            /**
             * Builds a vertical-tiles cache identity from a fully-populated
             * [QueryProductsRequest]. Strips fields that vary across requests for the
             * same logical query so all pages and debug-toggle variants share one slot.
             */
            fun verticalTilesCacheKeyFor(request: QueryProductsRequest): String {
                val sanitized = request.copy(
                    pageNumber = null,
                    requestPaginationInfo = null,
                    returnRetrievalAndRankingDebugInfo = null,
                    productContainerDefinition = null,
                    referrer = null,
                    doQuerySpellCheck = null,
                )
                val hashBytes = Hashing.murmur3_128().hashString(sanitized.toString(), Charsets.UTF_8).asBytes()
                return Base64.getEncoder().encodeToString(hashBytes)
            }
        }

        override fun getEnrichedDataByContainer(
            leanProductTilesWithBrands: LeanProductTilesWithBrands,
        ): EnrichedDataByContainer {
            val brands = leanProductTilesWithBrands.brands

            // Main grid containers (main grid, irrelevantProducts) share [mainGridRenderingConfig].
            // Brand carousel is EVALUATE scope. Using per-scope tile lists rather than a flat
            // cross-scope list prevents cross-scope tile duplication when the same product token
            // appears in both scopes with different impression IDs.
            val mainGridTiles = leanProductTilesWithBrands.products[mainGridRenderingConfig].orEmpty()
            val evaluateTiles = leanProductTilesWithBrands.products[LegacyRenderingConfig.EVALUATE].orEmpty()

            val containersToProductImpressionIds = mapOf(
                TOP_PICKS to topPicksProducts.mapNotNull { it.productCandidateId }.toList(),
                MAIN_SEARCH to mainProducts.mapNotNull { it.productCandidateId }.toList(),
                IRRELEVANT_CAROUSEL to irrelevantProducts.mapNotNull { it.productCandidateId }.toList(),
                BRAND_SEARCH to brandSearchProducts.mapNotNull { it.productCandidateId }.toList(),
            )

            val mainGridContainerIds = mapOf(
                TOP_PICKS to containersToProductImpressionIds.getValue(TOP_PICKS),
                MAIN_SEARCH to containersToProductImpressionIds.getValue(MAIN_SEARCH),
                IRRELEVANT_CAROUSEL to containersToProductImpressionIds.getValue(IRRELEVANT_CAROUSEL),
            )
            val evaluateContainerIds = mapOf(
                BRAND_SEARCH to containersToProductImpressionIds.getValue(BRAND_SEARCH),
            )

            val distributedProducts = distributeItemsToContainers(
                containers = mainGridContainerIds,
                items = mainGridTiles,
                keyExtractor = { it.product?.impressionId },
            ) + distributeItemsToContainers(
                containers = evaluateContainerIds,
                items = evaluateTiles,
                keyExtractor = { it.product?.impressionId },
            )

            // Log missing products for each container
            logMissingProductsInContainers(distributedProducts)

            val containersToBrandTokens = mapOf(
                TOP_PICKS to (distributedProducts[TOP_PICKS]?.mapNotNull { it.product?.brandToken } ?: listOf()),
                MAIN_SEARCH to (distributedProducts[MAIN_SEARCH]?.mapNotNull { it.product?.brandToken } ?: listOf()),
                IRRELEVANT_CAROUSEL to (distributedProducts[IRRELEVANT_CAROUSEL]?.mapNotNull { it.product?.brandToken } ?: listOf()),
                BRAND_SEARCH to (distributedProducts[BRAND_SEARCH]?.mapNotNull { it.product?.brandToken } ?: listOf()),
            )

            val distributedBrands = distributeItemsToContainers(
                containers = containersToBrandTokens,
                items = brands.entries,
                keyExtractor = { it.key },
            )

            return EnrichedDataByContainer(
                leanProductTileByContainer = distributedProducts,
                brandByContainer = distributedBrands.mapValues { (_, entries) ->
                    entries.associate { it.key.toToken<BRAND>() to it.value }
                },
            )
        }

        private fun logMissingProductsInContainers(
            distributedProducts: Map<ContainerName, List<LeanProductTile>>,
        ) {
            val containerToSourceProducts = mapOf(
                TOP_PICKS to topPicksProductList,
                MAIN_SEARCH to gridProducts,
                IRRELEVANT_CAROUSEL to irrelevantProductList,
                BRAND_SEARCH to brandRelatedProducts,
            )

            for ((containerName, sourceProducts) in containerToSourceProducts) {
                val expectedTokens = sourceProducts.mapNotNullToSet { it.token }
                val distributedTokens = distributedProducts[containerName]
                    .orEmpty()
                    .mapNotNullToSet { it.product?.token }
                val missingTokens = expectedTokens.subtract(distributedTokens)

                if (missingTokens.isNotEmpty()) {
                    logger.error(
                        "Layout SDUI search page: missing products in $containerName container: $missingTokens",
                    )
                    LayoutSDUISearchPageMetric.increment(
                        formatErrorStage = LayoutSDUISearchPageMetric.FormatErrorStage.ENRICHMENT,
                        requestInformation = searchPageTileEnrichmentContext.requestInformation,
                    )
                }
            }
        }

        /**
         * Applies tile customizations for product search pages:
         * 1. Container styles - grid surfaces get IMMERSIVE style when experiment enabled,
         *    carousels keep DEFAULT style
         */
        override fun applyTileCustomizations(
            containerStyleApplier: ProductTileContainerStyleApplier,
            enrichedData: EnrichedDataByContainer,
        ): EnrichedDataByContainer {
            val gridContainers = setOf(
                TOP_PICKS,
                MAIN_SEARCH,
                BRAND_SEARCH,
            )

            // Apply container styles and find similar metadata in a single pass
            return enrichedData.copy(
                leanProductTileByContainer = enrichedData.leanProductTileByContainer.mapValues { (containerName, tiles) ->
                    if (containerName in gridContainers) {
                        containerStyleApplier.applyForGridSurface(tiles)
                    } else {
                        tiles // irrelevantProductCarousel keeps default DEFAULT container style
                    }
                },
            )
        }
    }

    /**
     * Implementation of [SearchPageTileData] for the "Find Similar Products" page.
     *
     * This implementation has a simpler structure than [ProductSearchPageTileData]:
     * - Only a single [MAIN_SEARCH] container for all products
     * - All products are in the [LegacyRenderingConfig.DISCOVER] scope
     * - No brand search, BI results, or irrelevant carousel sections
     *
     * @param products The list of similar products to display
     * @param retrievalAndRankingDebugInfo Debug information from retrieval/ranking, if available
     */
    class FindSimilarProductPageTileData(
        private val products: List<ProductForEnrichment>,
        override val searchPageTileEnrichmentContext: SearchPageTileEnrichmentContext,
        private val getSimilarProductsRequest: GetSimilarProductsRequest?,
        private val primaryContainer: ProductSurfaceContainer =
            ProductSurfaceContainer.FIND_SIMILAR_RESULTS_PRIMARY_RESULTS,
    ) : SearchPageTileData() {

        override fun getAllProducts(): List<ProductForEnrichment> = products

        override fun getProductsByRenderingConfig(): Map<LegacyRenderingConfig, List<Token<PRODUCT>>> {
            return mapOf(
                LegacyRenderingConfig.DISCOVER to products
                    .map { it.token }
                    .distinct(),
            )
        }

        override fun getVerticalTilesCacheKey(retailerOrSessionToken: String): String? {
            val request = getSimilarProductsRequest ?: return null
            // parentProductToken is required to identify what product we're finding similar items for
            val parentProductToken = request.parentProductToken ?: return null
            // Use parentProductToken as the stable cache key identifier (parentQuery is optional context)
            val requestString = "find_similar:$parentProductToken"
            val hashBytes = Hashing.murmur3_128().hashString(requestString, Charsets.UTF_8).asBytes()
            val encoder = Base64.getEncoder()
            return encoder.encodeToString(retailerOrSessionToken.toByteArray()) + encoder.encodeToString(hashBytes)
        }

        override fun getVerticalTilesThresholdProducts(): VerticalTilesThresholdProducts {
            return VerticalTilesThresholdProducts(
                productTokensByImpressionId = products.mapNotNull { product ->
                    product.impressionId?.let { it to product.token }
                }.toMap(),
                container = Container.MAIN,
            )
        }

        override fun getContainerByImpressionId(): Map<String, ProductSurfaceContainer> {
            return products.mapNotNull { product ->
                product.impressionId?.let { it to primaryContainer }
            }.toMap()
        }

        override fun getEnrichedDataByContainer(
            leanProductTilesWithBrands: LeanProductTilesWithBrands,
        ): EnrichedDataByContainer {
            val leanProductTiles = leanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty()
            val brands = leanProductTilesWithBrands.brands

            // All products go to MAIN_SEARCH container
            val brandTokens = leanProductTiles.mapNotNull { it.product?.brandToken }

            return EnrichedDataByContainer(
                leanProductTileByContainer = mapOf(MAIN_SEARCH to leanProductTiles),
                brandByContainer = mapOf(
                    MAIN_SEARCH to brands.entries
                        .filter { it.key in brandTokens }
                        .associate { it.key.toToken<BRAND>() to it.value },
                ),
            )
        }

        /**
         * Applies tile customizations for find similar pages.
         *
         * 1. Applies container styles (grid surface style to MAIN_SEARCH)
         * 2. Optionally clears find similar metadata when [disableFindSimilarAction] is true
         *    (controlled by feature toggle in [LayoutSDUIFindSimilarPageFetcher])
         */
        override fun applyTileCustomizations(
            containerStyleApplier: ProductTileContainerStyleApplier,
            enrichedData: EnrichedDataByContainer,
        ): EnrichedDataByContainer {
            // Apply grid surface style to MAIN_SEARCH (the only container)
            // and optionally apply find similar metadata if context is provided
            return enrichedData.copy(
                leanProductTileByContainer = enrichedData.leanProductTileByContainer.mapValues { (_, tiles) ->
                    var result = containerStyleApplier.applyForGridSurface(tiles)
                    result = applyFindSimilarMetadata(result, searchPageTileEnrichmentContext.disableFindSimilarAction)
                    result
                },
            )
        }

        /**
         * Applies find similar metadata to product tiles based on context.
         *
         * The experiment check for find-similar is done in [LeanProductTileProducer] which sets
         * [findSimilarProductsMetadata] on discovery tiles when enabled.
         *
         * @param disableFindSimilarAction When true, clears findSimilarProductsMetadata from tiles.
         *   When false, sets the metadata to track recursion events.
         */
        private fun applyFindSimilarMetadata(
            tiles: List<LeanProductTile>,
            disableFindSimilarAction: Boolean,
        ): List<LeanProductTile> {
            return if (disableFindSimilarAction) {
                tiles.map { tile ->
                    tile.copy(findSimilarProductsMetadata = null)
                }
            } else {
                // Set the meta data with recursionCounter + 1 for tracking when users clicks on the find-similar action again.
                // For image-based requests without existing metadata, create fresh metadata with recursionCounter = 1
                val existingMetadata = getSimilarProductsRequest?.findSimilarProductsMetadata
                val nextRecursionMetadata = if (existingMetadata != null) {
                    existingMetadata.copy(
                        recursionCounter = (existingMetadata.recursionCounter ?: 0) + 1,
                    )
                } else {
                    FindSimilarProductsMetadata(
                        recursionCounter = 1,
                    )
                }
                tiles.map { tile ->
                    tile.copy(findSimilarProductsMetadata = nextRecursionMetadata)
                }
            }
        }
    }
}

private fun Sequence<RpcProductProto>.productTokensByImpressionId(): Map<String, Token<PRODUCT>> {
    return mapNotNull { product ->
        val impressionId = product.productCandidateId ?: return@mapNotNull null
        val productToken = product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
        impressionId to productToken
    }.toMap()
}
