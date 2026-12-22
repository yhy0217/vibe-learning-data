package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.SearchContainerVerticalImageChecker.Container
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES
import com.faire.proto.data.SearchSduiContainer
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.search.ContainerType
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchPageTileData.ContainerName
import com.faire.search.SearchPageTileData.EnrichedDataByContainer
import com.faire.search.SearchPageTileData.ProductSearchPageTileData
import com.faire.search.SearchPageTileData.SearchPageTileEnrichmentContext
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductSearchPageTileDataTest {

    private val mainProductToken = Token.generate<PRODUCT>().id
    private val brandProductToken = Token.generate<PRODUCT>().id
    private val topPicksTokens = List(2) { Token.generate<PRODUCT>().id }

    @Test
    fun `main grid products are grouped under the supplied request scope`() {
        val tileData = buildTileData(mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION)

        val byScope = tileData.getProductsByRenderingConfig()

        assertThat(byScope[LegacyRenderingConfig.DISCOVER_MISSION]?.map { it.id })
            .containsExactly(mainProductToken)
    }

    @Test
    fun `brand search products are always grouped under EVALUATE`() {
        val tileData = buildTileData(mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION)

        val byScope = tileData.getProductsByRenderingConfig()

        assertThat(byScope[LegacyRenderingConfig.EVALUATE]?.map { it.id })
            .containsExactly(brandProductToken)
    }

    @Test
    fun `getVerticalTilesCacheKey returns null when no key was supplied`() {
        val tileData = buildTileData(
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            verticalTilesCacheKey = null,
        )

        assertThat(tileData.getVerticalTilesCacheKey("retailer-1")).isNull()
    }

    @Test
    fun `getVerticalTilesCacheKey produces distinct keys for distinct identities`() {
        val first = buildTileData(
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            verticalTilesCacheKey = "mission:mission-a:",
        )
        val second = buildTileData(
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            verticalTilesCacheKey = "mission:mission-b:",
        )

        val firstKey = first.getVerticalTilesCacheKey("retailer-1")
        val secondKey = second.getVerticalTilesCacheKey("retailer-1")

        assertThat(firstKey).isNotNull()
        assertThat(secondKey).isNotNull()
        assertThat(firstKey).isNotEqualTo(secondKey)
    }

    @Test
    fun `v2 page data groups products into the same scopes as v1`() {
        val v1TileData = buildTileData(mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION)
        val v2TileData = ProductSearchPageTileData.from(
            pageData = ProductSearchSduiResponseData.fromV2(
                SearchProductsSduiV2Response(
                    containers = listOf(
                        SearchSduiContainer(
                            type = ContainerType.PRIMARY_GRID,
                            products = listOf(RpcProduct(token = mainProductToken)),
                        ),
                        SearchSduiContainer(
                            type = ContainerType.BRAND_RELATED,
                            products = listOf(RpcProduct(token = brandProductToken)),
                        ),
                    ),
                ),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            verticalTilesCacheKey = null,
        )

        assertThat(v2TileData.getProductsByRenderingConfig().mapValues { (_, tokens) -> tokens.map { it.id } })
            .isEqualTo(v1TileData.getProductsByRenderingConfig().mapValues { (_, tokens) -> tokens.map { it.id } })
    }

    @Test
    fun `getAllProducts keeps the first product when impression ids are duplicated`() {
        val firstToken = Token.generate<PRODUCT>().id
        val secondToken = Token.generate<PRODUCT>().id
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(
                    RpcProduct(token = firstToken, productCandidateId = "dup-id"),
                    RpcProduct(token = secondToken, productCandidateId = "dup-id"),
                ),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        val products = tileData.getAllProducts()

        assertThat(products.map { it.token.id }).containsExactly(firstToken)
        assertThat(products.single().impressionId).isEqualTo("dup-id")
    }

    @Test
    fun `getAllProducts keeps the first product when the same impression id appears in another container`() {
        val gridToken = Token.generate<PRODUCT>().id
        val brandToken = Token.generate<PRODUCT>().id
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = gridToken, productCandidateId = "shared-id")),
                brandRelatedProducts = listOf(RpcProduct(token = brandToken, productCandidateId = "shared-id")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        val products = tileData.getAllProducts()

        assertThat(products.map { it.token.id }).containsExactly(gridToken)
        assertThat(products.single().impressionId).isEqualTo("shared-id")
    }

    @Test
    fun `getVerticalTilesThresholdProducts uses brand search when present`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
                irrelevantProducts = listOf(RpcProduct(token = Token.generate<PRODUCT>().id, productCandidateId = "irr-1")),
                brandRelatedProducts = listOf(RpcProduct(token = brandProductToken, productCandidateId = "brand-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        with(tileData.getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.BRAND)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("brand-1", brandProductToken.toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getVerticalTilesThresholdProducts falls back to main grid when brand search has no ids`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
                brandRelatedProducts = listOf(RpcProduct(token = brandProductToken, productCandidateId = null)),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        with(tileData.getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.MAIN)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("main-1", mainProductToken.toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getVerticalTilesThresholdProducts uses main grid when brand search is absent`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
                irrelevantProducts = listOf(RpcProduct(token = Token.generate<PRODUCT>().id, productCandidateId = "irr-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        with(tileData.getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.MAIN)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("main-1", mainProductToken.toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getVerticalTilesThresholdProducts uses top picks when brand search is absent`() {
        val tileData = ProductSearchPageTileData(
            gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
            irrelevantProductList = listOf(),
            brandRelatedProducts = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
            topPicksProductList = listOf(
                RpcProduct(token = topPicksTokens[0], productCandidateId = "top-1"),
                RpcProduct(token = topPicksTokens[1], productCandidateId = "top-2"),
            ),
        )

        with(tileData.getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.TOP_PICKS)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("top-1", topPicksTokens[0].toToken<PRODUCT>()),
                entry("top-2", topPicksTokens[1].toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getVerticalTilesThresholdProducts prefers brand search over top picks`() {
        with(topPicksTileData().getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.BRAND)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("brand-1", brandProductToken.toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getVerticalTilesThresholdProducts falls back to main grid when top picks have no ids`() {
        val tileData = ProductSearchPageTileData(
            gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
            irrelevantProductList = listOf(),
            brandRelatedProducts = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
            topPicksProductList = listOf(RpcProduct(token = topPicksTokens[0], productCandidateId = null)),
        )

        with(tileData.getVerticalTilesThresholdProducts()) {
            assertThat(container).isEqualTo(Container.MAIN)
            assertThat(productTokensByImpressionId).containsExactly(
                entry("main-1", mainProductToken.toToken<PRODUCT>()),
            )
        }
    }

    @Test
    fun `getContainerByImpressionId maps main irrelevance and brand containers`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
                irrelevantProducts = listOf(RpcProduct(token = Token.generate<PRODUCT>().id, productCandidateId = "irr-1")),
                brandRelatedProducts = listOf(RpcProduct(token = brandProductToken, productCandidateId = "brand-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("main-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS),
            entry("irr-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL),
            entry("brand-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS),
        )
    }

    @Test
    fun `getContainerByImpressionId keeps main grid when impression id collides with irrelevance`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "shared-1")),
                irrelevantProducts = listOf(RpcProduct(token = Token.generate<PRODUCT>().id, productCandidateId = "shared-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("shared-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS),
        )
    }

    @Test
    fun `getContainerByImpressionId uses missions container when provided`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "mission-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
            mainContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
        )

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("mission-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID),
        )
    }

    @Test
    fun `getAllProducts lists top picks products ahead of the main grid`() {
        val tileData = topPicksTileData()

        assertThat(tileData.getAllProducts().map { it.impressionId })
            .containsExactly("top-1", "top-2", "main-1", "brand-1")
    }

    @Test
    fun `top picks products are grouped under the main grid scope ahead of main grid products`() {
        val tileData = topPicksTileData()

        val byScope = tileData.getProductsByRenderingConfig()

        assertThat(byScope[LegacyRenderingConfig.DISCOVER]?.map { it.id })
            .containsExactly(topPicksTokens[0], topPicksTokens[1], mainProductToken)
        assertThat(byScope[LegacyRenderingConfig.EVALUATE]?.map { it.id })
            .containsExactly(brandProductToken)
    }

    @Test
    fun `getContainerByImpressionId maps top picks container`() {
        val tileData = topPicksTileData()

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("top-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS),
            entry("top-2", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS),
            entry("main-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS),
            entry("brand-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS),
        )
    }

    @Test
    fun `getContainerByImpressionId keeps top picks when impression id collides with main grid`() {
        val tileData = ProductSearchPageTileData(
            gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "shared-1")),
            irrelevantProductList = listOf(),
            brandRelatedProducts = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
            topPicksProductList = listOf(RpcProduct(token = topPicksTokens[0], productCandidateId = "shared-1")),
        )

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("shared-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS),
        )
    }

    @Test
    fun `from carries top picks products from page data`() {
        val tileData = ProductSearchPageTileData.from(
            pageData = ProductSearchSduiResponseData.fromV2(
                SearchProductsSduiV2Response(
                    containers = listOf(
                        SearchSduiContainer(
                            type = ContainerType.PRIMARY_GRID,
                            products = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
                        ),
                        SearchSduiContainer(
                            type = ContainerType.TOP_PICKS,
                            products = listOf(RpcProduct(token = topPicksTokens[0], productCandidateId = "top-1")),
                        ),
                    ),
                ),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        assertThat(tileData.getContainerByImpressionId()).containsExactly(
            entry("top-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS),
            entry("main-1", ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS),
        )
    }

    @Test
    fun `getEnrichedDataByContainer distributes tiles into the top picks container`() {
        val tileData = topPicksTileData()

        val enriched = tileData.getEnrichedDataByContainer(
            LeanProductTilesWithBrands(
                products = mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        leanTile(token = mainProductToken, impressionId = "main-1"),
                        leanTile(token = topPicksTokens[1], impressionId = "top-2"),
                        leanTile(token = topPicksTokens[0], impressionId = "top-1"),
                    ),
                    LegacyRenderingConfig.EVALUATE to listOf(
                        leanTile(token = brandProductToken, impressionId = "brand-1"),
                    ),
                ),
                brands = mapOf(),
            ),
        )

        assertThat(enriched.leanProductTileByContainer[ContainerName.TOP_PICKS]?.map { it.product?.impressionId })
            .containsExactly("top-1", "top-2")
        assertThat(enriched.leanProductTileByContainer[ContainerName.MAIN_SEARCH]?.map { it.product?.impressionId })
            .containsExactly("main-1")
        assertThat(enriched.leanProductTileByContainer[ContainerName.BRAND_SEARCH]?.map { it.product?.impressionId })
            .containsExactly("brand-1")
    }

    @Test
    fun `getEnrichedDataByContainer leaves the top picks container empty without top picks products`() {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
                gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
            ),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = null,
        )

        val enriched = tileData.getEnrichedDataByContainer(
            LeanProductTilesWithBrands(
                products = mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(leanTile(token = mainProductToken, impressionId = "main-1")),
                ),
                brands = mapOf(),
            ),
        )

        assertThat(enriched.leanProductTileByContainer[ContainerName.TOP_PICKS].orEmpty()).isEmpty()
        assertThat(enriched.leanProductTileByContainer[ContainerName.MAIN_SEARCH]).hasSize(1)
    }

    @Test
    fun `applyTileCustomizations applies the grid surface style to top picks tiles`() {
        val containerStyleApplier = mockk<ProductTileContainerStyleApplier> {
            every { applyForGridSurface(any()) } answers {
                firstArg<List<LeanProductTile>>().map { it.copy(containerStyle = LeanProductTile.ContainerStyle.IMMERSIVE) }
            }
        }
        val topPicksTile = leanTile(token = topPicksTokens[0], impressionId = "top-1")
        val irrelevantTile = leanTile(token = Token.generate<PRODUCT>().id, impressionId = "irr-1")

        val customized = topPicksTileData().applyTileCustomizations(
            containerStyleApplier = containerStyleApplier,
            enrichedData = EnrichedDataByContainer(
                leanProductTileByContainer = mapOf(
                    ContainerName.TOP_PICKS to listOf(topPicksTile),
                    ContainerName.IRRELEVANT_CAROUSEL to listOf(irrelevantTile),
                ),
                brandByContainer = mapOf(),
            ),
        )

        assertThat(customized.leanProductTileByContainer.getValue(ContainerName.TOP_PICKS).map { it.containerStyle })
            .containsExactly(LeanProductTile.ContainerStyle.IMMERSIVE)
        assertThat(customized.leanProductTileByContainer.getValue(ContainerName.IRRELEVANT_CAROUSEL))
            .containsExactly(irrelevantTile)
    }

    @Test
    fun `verticalTilesCacheKeyFor ignores referrer`() {
        val request = QueryProductsRequest(query = "dress")
        val requestWithReferrer = request.copy(
            referrer = SearchRequestReferrer(referrerType = SUGGESTIONS_RECENT_SEARCHES),
        )

        assertThat(ProductSearchPageTileData.verticalTilesCacheKeyFor(requestWithReferrer))
            .isEqualTo(ProductSearchPageTileData.verticalTilesCacheKeyFor(request))
    }

    @Test
    fun `verticalTilesCacheKeyFor ignores doQuerySpellCheck`() {
        val request = QueryProductsRequest(query = "dress", doQuerySpellCheck = false)
        val requestWithSpellCheck = request.copy(doQuerySpellCheck = true)

        assertThat(ProductSearchPageTileData.verticalTilesCacheKeyFor(requestWithSpellCheck))
            .isEqualTo(ProductSearchPageTileData.verticalTilesCacheKeyFor(request))
    }

    private fun buildTileData(
        mainGridRenderingConfig: LegacyRenderingConfig,
        verticalTilesCacheKey: String? = null,
    ): ProductSearchPageTileData = ProductSearchPageTileData(
        searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(
            gridProducts = listOf(RpcProduct(token = mainProductToken)),
            brandRelatedProducts = listOf(RpcProduct(token = brandProductToken)),
        ),
        searchPageTileEnrichmentContext = enrichmentContext(),
        mainGridRenderingConfig = mainGridRenderingConfig,
        verticalTilesCacheKey = verticalTilesCacheKey,
    )

    private fun topPicksTileData(): ProductSearchPageTileData = ProductSearchPageTileData(
        gridProducts = listOf(RpcProduct(token = mainProductToken, productCandidateId = "main-1")),
        irrelevantProductList = listOf(),
        brandRelatedProducts = listOf(RpcProduct(token = brandProductToken, productCandidateId = "brand-1")),
        searchPageTileEnrichmentContext = enrichmentContext(),
        mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
        verticalTilesCacheKey = null,
        topPicksProductList = listOf(
            RpcProduct(token = topPicksTokens[0], productCandidateId = "top-1"),
            RpcProduct(token = topPicksTokens[1], productCandidateId = "top-2"),
        ),
    )

    private fun leanTile(token: String, impressionId: String): LeanProductTile = LeanProductTile(
        product = LeanProductTile.LeanProduct(token = token, impressionId = impressionId),
    )

    private fun enrichmentContext(): SearchPageTileEnrichmentContext {
        return SearchPageTileEnrichmentContext(
            retrievalAndRankingDebugInfo = null,
            sessionData = null,
            pageNumber = 1L,
        )
    }
}
