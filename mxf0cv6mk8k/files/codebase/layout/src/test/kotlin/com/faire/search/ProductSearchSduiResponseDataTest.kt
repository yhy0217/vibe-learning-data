package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.QueryTransformationResult
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RetrievalDebugInfo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiInternalPaginationData
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.data.SearchSduiContainer
import com.faire.proto.languages.Language
import com.faire.proto.search.ContainerType
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.ProductSearchResults
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductSearchSduiResponseDataTest {
    private val gridProduct = RpcProduct(token = "p_grid")
    private val irrelevantProduct = RpcProduct(token = "p_irrelevant")
    private val brandProduct = RpcProduct(token = "p_brand")

    @Test
    fun `fromV1 maps flat response fields`() {
        val debugInfo = RetrievalAndRankingDebugInfo()
        val pageData = ProductSearchSduiResponseData.fromV1(
            SearchProductsRpcSduiResponse(
                gridProducts = listOf(gridProduct),
                irrelevantProducts = listOf(irrelevantProduct),
                brandRelatedProducts = listOf(brandProduct),
                originatingDataFetchId = "origin-1",
                postSlottingCandidateSetId = "kq5u8hpqx3tc4fmjdgbn",
                cachedRequestId = "cached-1",
                settingsToAssignOnResultsView = listOf("SETTING_A"),
                retrievalAndRankingDebugInfo = debugInfo,
                organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
                paginationData = PaginationData(pageNumber = 2L, pageSize = 36L),
                suggestedBrandToken = "b_suggested",
            ),
        )

        with(pageData) {
            assertThat(gridProducts).containsExactly(gridProduct)
            assertThat(irrelevantProducts).containsExactly(irrelevantProduct)
            assertThat(brandRelatedProducts).containsExactly(brandProduct)
            assertThat(originatingDataFetchId).isEqualTo("origin-1")
            assertThat(postSlottingCandidateSetId).isEqualTo("kq5u8hpqx3tc4fmjdgbn")
            assertThat(cachedRequestId).isEqualTo("cached-1")
            assertThat(settingsToAssignOnResultsView).containsExactly("SETTING_A")
            assertThat(retrievalAndRankingDebugInfo).isSameAs(debugInfo)
            assertThat(organicRelevanceClassification).isEqualTo(OrganicRelevanceClassification.HIGH)
            assertThat(paginationData?.pageNumber).isEqualTo(2L)
            assertThat(suggestedBrandToken).isEqualTo("b_suggested")
            assertThat(isMainGridEmpty).isFalse()
        }
    }

    @Test
    fun `fromV2 maps containers and renamed page fields`() {
        val debugInfo = RetrievalAndRankingDebugInfo()
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                        retrievalAndRankingDebugInfo = debugInfo,
                        settingsToAssignOnResultsView = listOf("SETTING_B"),
                        sduiPaginationData = SearchProductsRpcSduiInternalPaginationData(
                            pageNumber = 1L,
                            pageSize = 36L,
                            pageCount = 4L,
                            totalResults = 100L,
                        ),
                    ),
                    SearchSduiContainer(
                        type = ContainerType.IRRELEVANCE_CAROUSEL,
                        products = listOf(irrelevantProduct),
                        organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
                    ),
                    SearchSduiContainer(
                        type = ContainerType.BRAND_RELATED,
                        products = listOf(brandProduct),
                        suggestedBrandToken = "b_suggested",
                    ),
                ),
                originatingDataFetchId = "origin-2",
                postSlottingCandidateSetId = "w7cd2ma4fzr9xyt6heqp",
                cachedDataFetchId = "cached-2",
            ),
        )

        with(pageData) {
            assertThat(gridProducts).containsExactly(gridProduct)
            assertThat(irrelevantProducts).containsExactly(irrelevantProduct)
            assertThat(brandRelatedProducts).containsExactly(brandProduct)
            assertThat(originatingDataFetchId).isEqualTo("origin-2")
            assertThat(postSlottingCandidateSetId).isEqualTo("w7cd2ma4fzr9xyt6heqp")
            assertThat(cachedRequestId).isEqualTo("cached-2")
            assertThat(settingsToAssignOnResultsView).containsExactly("SETTING_B")
            assertThat(retrievalAndRankingDebugInfo).isSameAs(debugInfo)
            assertThat(organicRelevanceClassification).isEqualTo(OrganicRelevanceClassification.HIGH)
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1L,
                    pageSize = 36L,
                    pageCount = 4L,
                    totalResults = 100L,
                ),
            )
            assertThat(suggestedBrandToken).isEqualTo("b_suggested")
            assertThat(isMainGridEmpty).isFalse()
        }
    }

    @Test
    fun `fromV2 has no suggested brand token when the brand-related container is absent`() {
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                    ),
                ),
            ),
        )

        with(pageData) {
            assertThat(brandRelatedProducts).isEmpty()
            assertThat(suggestedBrandToken).isNull()
        }
    }

    @Test
    fun `fromV2 maps the top picks container`() {
        val topPicksProduct = RpcProduct(token = "p_top_picks")
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                    ),
                    SearchSduiContainer(
                        type = ContainerType.TOP_PICKS,
                        products = listOf(topPicksProduct),
                    ),
                ),
            ),
        )

        assertThat(pageData.topPicksProducts).containsExactly(topPicksProduct)
        assertThat(pageData.gridProducts).containsExactly(gridProduct)
    }

    @Test
    fun `fromV2 has no top picks products when the top picks container is absent`() {
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                    ),
                ),
            ),
        )

        assertThat(pageData.topPicksProducts).isEmpty()
    }

    @Test
    fun `top picks only page is not an empty main grid and renders top picks tokens first`() {
        val topPicksProduct = RpcProduct(token = "p_top_picks")
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(type = ContainerType.TOP_PICKS, products = listOf(topPicksProduct)),
                    SearchSduiContainer(type = ContainerType.IRRELEVANCE_CAROUSEL, products = listOf(irrelevantProduct)),
                ),
            ),
        )

        assertThat(pageData.isMainGridEmpty).isFalse()
        assertThat(pageData.renderedProductTokens).containsExactly("p_top_picks", "p_irrelevant")
    }

    @Test
    fun `fromV2 merges top picks debug rows ahead of the primary rows in debug product key order`() {
        val topPicksProduct = RpcProduct(token = "p_top_picks")
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                        retrievalAndRankingDebugInfo = debugInfo(listOf("p_grid", "p_irrelevant"), query = "primary"),
                    ),
                    SearchSduiContainer(type = ContainerType.IRRELEVANCE_CAROUSEL, products = listOf(irrelevantProduct)),
                    SearchSduiContainer(
                        type = ContainerType.TOP_PICKS,
                        products = listOf(topPicksProduct),
                        retrievalAndRankingDebugInfo = debugInfo(listOf("p_top_picks"), query = "top_picks"),
                    ),
                ),
            ),
        )

        assertThat(pageData.debugProductKeys()).containsExactly("p_top_picks", "p_grid", "p_irrelevant")
        with(pageData.retrievalAndRankingDebugInfo!!) {
            assertThat(retrievalDebugInfo!!.orderedSourcesInfo.map { it.selectedSource?.namedQuery })
                .containsExactly("p_top_picks", "p_grid", "p_irrelevant")
            assertThat(rankingDebugInfoForProducts.map { it.steps.single().name })
                .containsExactly("p_top_picks", "p_grid", "p_irrelevant")
            assertThat(retrievalDebugInfo!!.queries.map { it.namedQuery }).containsExactly("top_picks", "primary")
        }
    }

    @Test
    fun `fromV2 keeps primary debug rows aligned when top picks carries no debug info`() {
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(gridProduct),
                        retrievalAndRankingDebugInfo = debugInfo(listOf("p_grid"), query = "primary"),
                    ),
                    SearchSduiContainer(
                        type = ContainerType.TOP_PICKS,
                        products = listOf(RpcProduct(token = "p_top_picks")),
                    ),
                ),
            ),
        )

        with(pageData.retrievalAndRankingDebugInfo!!) {
            assertThat(retrievalDebugInfo!!.orderedSourcesInfo.map { it.selectedSource?.namedQuery })
                .containsExactly(null, "p_grid")
            assertThat(rankingDebugInfoForProducts.map { it.steps.singleOrNull()?.name })
                .containsExactly(null, "p_grid")
        }
    }

    @Test
    fun `fromV2 has no debug info when no container carries it`() {
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(type = ContainerType.PRIMARY_GRID, products = listOf(gridProduct)),
                    SearchSduiContainer(
                        type = ContainerType.TOP_PICKS,
                        products = listOf(RpcProduct(token = "p_top_picks")),
                    ),
                ),
            ),
        )

        assertThat(pageData.retrievalAndRankingDebugInfo).isNull()
    }

    @Test
    fun `fromV1 has no top picks products`() {
        val pageData = ProductSearchSduiResponseData.fromV1(
            SearchProductsRpcSduiResponse(gridProducts = listOf(gridProduct)),
        )

        assertThat(pageData.topPicksProducts).isEmpty()
    }

    @Test
    fun `maps originatingDataFetchV2Id for top picks products`() {
        val pageData = ProductSearchSduiResponseData.fromV2(
            SearchProductsSduiV2Response(
                containers = listOf(
                    SearchSduiContainer(
                        type = ContainerType.PRIMARY_GRID,
                        products = listOf(
                            RpcProduct(productCandidateId = "impression-grid", originatingDataFetchV2Id = "nuzea72feyacqza764ue"),
                        ),
                    ),
                    SearchSduiContainer(
                        type = ContainerType.TOP_PICKS,
                        products = listOf(
                            RpcProduct(productCandidateId = "impression-top-picks", originatingDataFetchV2Id = "evf9ksrzy9aw4sn3n459"),
                        ),
                    ),
                ),
            ),
        )

        assertThat(pageData.originatingDataFetchV2IdByImpressionId()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "impression-grid" to "nuzea72feyacqza764ue",
                "impression-top-picks" to "evf9ksrzy9aw4sn3n459",
            ),
        )
    }

    @Test
    fun `maps originatingDataFetchV2Id by product candidate id across the grid and carousels`() {
        val pageData = ProductSearchSduiResponseData.fromV1(
            SearchProductsRpcSduiResponse(
                gridProducts = listOf(
                    RpcProduct(productCandidateId = "impression-grid-organic", originatingDataFetchV2Id = "nuzea72feyacqza764ue"),
                    RpcProduct(productCandidateId = "impression-grid-ads", originatingDataFetchV2Id = "evf9ksrzy9aw4sn3n459"),
                    RpcProduct(productCandidateId = "impression-grid-unattributed"),
                ),
                irrelevantProducts = listOf(
                    RpcProduct(productCandidateId = "impression-irrelevant", originatingDataFetchV2Id = "fpsfcxngwdfdugact89q"),
                ),
                brandRelatedProducts = listOf(
                    RpcProduct(productCandidateId = "impression-brand-related", originatingDataFetchV2Id = "5mft72vw28tg4k25kxw2"),
                ),
            ),
        )

        assertThat(pageData.originatingDataFetchV2IdByImpressionId()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "impression-grid-organic" to "nuzea72feyacqza764ue",
                "impression-grid-ads" to "evf9ksrzy9aw4sn3n459",
                "impression-irrelevant" to "fpsfcxngwdfdugact89q",
                "impression-brand-related" to "5mft72vw28tg4k25kxw2",
            ),
        )
    }

    @Test
    fun `from uses v1 when only response is set`() {
        val v1Product = RpcProduct(token = "p_v1")
        val pageData = ProductSearchSduiResponseData.from(
            ProductSearchResults(
                response = SearchProductsRpcSduiResponse(gridProducts = listOf(v1Product)),
            ),
        )

        assertThat(pageData.gridProducts).containsExactly(v1Product)
    }

    @Test
    fun `from uses v2 when only v2Response is set`() {
        val v2Product = RpcProduct(token = "p_v2")
        val pageData = ProductSearchSduiResponseData.from(
            ProductSearchResults(
                v2Response = SearchProductsSduiV2Response(
                    containers = listOf(
                        SearchSduiContainer(
                            type = ContainerType.PRIMARY_GRID,
                            products = listOf(v2Product),
                        ),
                    ),
                ),
            ),
        )

        assertThat(pageData.gridProducts).containsExactly(v2Product)
    }

    @Test
    fun `from prefers v1 when both are set`() {
        val v1Product = RpcProduct(token = "p_v1")
        val v2Product = RpcProduct(token = "p_v2")
        val pageData = ProductSearchSduiResponseData.from(
            ProductSearchResults(
                response = SearchProductsRpcSduiResponse(gridProducts = listOf(v1Product)),
                v2Response = SearchProductsSduiV2Response(
                    containers = listOf(
                        SearchSduiContainer(
                            type = ContainerType.PRIMARY_GRID,
                            products = listOf(v2Product),
                        ),
                    ),
                ),
            ),
        )

        assertThat(pageData.gridProducts).containsExactly(v1Product)
    }

    @Test
    fun `query correction uses rewrite when rewrite changes spell check output`() {
        val correction = processQueryTextResponse(
            normalizedQuery = "ceramic coffee mugs",
            normalizedBaseline = "cute coffe mugs",
            spellCheckedQuery = "cute coffee mugs",
            rewrittenQuery = "ceramic coffee mugs",
        ).toQueryCorrection()

        with(correction!!) {
            assertThat(query).isEqualTo("ceramic coffee mugs")
            assertThat(source).isEqualTo(QueryTransformationType.QUERY_REWRITE)
        }
    }

    @Test
    fun `query correction preserves spell check source for identity rewrite`() {
        val correction = processQueryTextResponse(
            normalizedQuery = "cute coffee mugs",
            normalizedBaseline = "cute coffe mugs",
            spellCheckedQuery = "cute coffee mugs",
            rewrittenQuery = "cute coffee mugs",
        ).toQueryCorrection()

        with(correction!!) {
            assertThat(query).isEqualTo("cute coffee mugs")
            assertThat(source).isEqualTo(QueryTransformationType.SPELL_CHECK)
        }
    }

    @Test
    fun `query correction ignores unchanged effective query`() {
        val correction = processQueryTextResponse(
            normalizedQuery = "coffee mugs",
            normalizedBaseline = "coffee mugs",
            rewrittenQuery = "coffee mugs",
        ).toQueryCorrection()

        assertThat(correction).isNull()
    }

    private fun debugInfo(keys: List<String>, query: String): RetrievalAndRankingDebugInfo {
        return RetrievalAndRankingDebugInfo(
            retrievalDebugInfo = RetrievalDebugInfo(
                orderedSourcesInfo = keys.map { key ->
                    RetrievalSourcesInfoPerProduct(selectedSource = RetrievalSourceInfo(namedQuery = key))
                },
                queries = listOf(RetrievalQuery(namedQuery = query)),
            ),
            rankingDebugInfoForProducts = keys.map { key ->
                RankingCandidateDebugInfo(steps = listOf(RankingCandidateDebugStepInfo(name = key)))
            },
        )
    }

    private fun processQueryTextResponse(
        normalizedQuery: String,
        normalizedBaseline: String,
        spellCheckedQuery: String? = null,
        rewrittenQuery: String? = null,
    ): ProcessQueryTextResponse {
        return ProcessQueryTextResponse(
            processedQueryTexts = ProcessedQueryTexts(normalizedQuery = normalizedQuery),
            queryTransformationResults = listOfNotNull(
                QueryTransformationResult(
                    queryTransformationType = QueryTransformationType.NORMALIZATION_DEFAULT,
                    queryText = normalizedBaseline,
                    language = Language.ENG.name,
                ),
                spellCheckedQuery?.let {
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.SPELL_CHECK,
                        queryText = it,
                        language = Language.ENG.name,
                    )
                },
                rewrittenQuery?.let {
                    QueryTransformationResult(
                        queryTransformationType = QueryTransformationType.QUERY_REWRITE,
                        queryText = it,
                        language = Language.ENG.name,
                    )
                },
            ),
        )
    }
}
