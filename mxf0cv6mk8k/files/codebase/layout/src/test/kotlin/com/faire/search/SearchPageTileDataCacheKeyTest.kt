package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchPageTileData.FindSimilarProductPageTileData
import com.faire.search.SearchPageTileData.ProductSearchPageTileData
import com.faire.search.SearchPageTileData.SearchPageTileEnrichmentContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val PAGE_NUMBER = 1L

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SearchPageTileDataCacheKeyTest {

    @ParameterizedTest
    @MethodSource("productSearchCacheKeyCases")
    fun `ProductSearchPageTileData getVerticalTilesCacheKey matches expected Base64 output`(
        retailerOrSessionToken: String,
        verticalTilesCacheKey: String,
        expectedCacheKey: String,
    ) {
        val tileData = ProductSearchPageTileData(
            searchProductsRpcSduiResponse = SearchProductsRpcSduiResponse(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            mainGridRenderingConfig = LegacyRenderingConfig.DISCOVER,
            verticalTilesCacheKey = verticalTilesCacheKey,
        )

        assertThat(tileData.getVerticalTilesCacheKey(retailerOrSessionToken)).isEqualTo(expectedCacheKey)
    }

    @ParameterizedTest
    @MethodSource("verticalTilesCacheKeyForCases")
    fun `ProductSearchPageTileData verticalTilesCacheKeyFor matches expected Base64 output`(
        query: String,
        expectedCacheKey: String,
    ) {
        val request = QueryProductsRequest(query = query)

        assertThat(ProductSearchPageTileData.verticalTilesCacheKeyFor(request)).isEqualTo(expectedCacheKey)
    }

    @Test
    fun `FindSimilarProductPageTileData getVerticalTilesCacheKey returns null when request is null`() {
        val tileData = FindSimilarProductPageTileData(
            products = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            getSimilarProductsRequest = null,
        )

        assertThat(tileData.getVerticalTilesCacheKey("r_retailer")).isNull()
    }

    @Test
    fun `FindSimilarProductPageTileData getVerticalTilesCacheKey returns null when parentProductToken is null`() {
        val tileData = FindSimilarProductPageTileData(
            products = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            getSimilarProductsRequest = GetSimilarProductsRequest(parentProductToken = null),
        )

        assertThat(tileData.getVerticalTilesCacheKey("r_retailer")).isNull()
    }

    @ParameterizedTest
    @MethodSource("findSimilarCacheKeyCases")
    fun `FindSimilarProductPageTileData getVerticalTilesCacheKey matches expected Base64 output`(
        retailerOrSessionToken: String,
        parentProductToken: String,
        expectedCacheKey: String,
    ) {
        val tileData = FindSimilarProductPageTileData(
            products = listOf(),
            searchPageTileEnrichmentContext = enrichmentContext(),
            getSimilarProductsRequest = GetSimilarProductsRequest(parentProductToken = parentProductToken),
        )

        assertThat(tileData.getVerticalTilesCacheKey(retailerOrSessionToken)).isEqualTo(expectedCacheKey)
    }

    private fun enrichmentContext(): SearchPageTileEnrichmentContext {
        return SearchPageTileEnrichmentContext(
            retrievalAndRankingDebugInfo = null,
            sessionData = null,
            pageNumber = PAGE_NUMBER,
        )
    }

    companion object {
        @JvmStatic
        fun productSearchCacheKeyCases(): List<Arguments> {
            return listOf(
                Arguments.of("ab~cd?x", "uv~wx?y", "YWJ+Y2Q/eA==dXZ+d3g/eQ=="),
                Arguments.of("ab~cd?xy", "uv~wx?yz", "YWJ+Y2Q/eHk=dXZ+d3g/eXo="),
                Arguments.of("ab~cd?", "uv~wx?", "YWJ+Y2Q/dXZ+d3g/"),
                Arguments.of(
                    "r_café_€_🎉",
                    "mission:café_€_🎉",
                    "cl9jYWbDqV/igqxf8J+OiQ==bWlzc2lvbjpjYWbDqV/igqxf8J+OiQ==",
                ),
                Arguments.of(
                    "r_session_0123456789abcdef0123456789abcdef0123456789abcdef_ab~cd?",
                    "mission:0123456789abcdef0123456789abcdef0123456789abcdef_uv~wx?",
                    "cl9zZXNzaW9uXzAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZl9hYn5jZD8=bWlzc2lvbjowMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWZfdXZ+d3g/",
                ),
            )
        }

        @JvmStatic
        fun verticalTilesCacheKeyForCases(): List<Arguments> {
            return listOf(
                Arguments.of("candle_17", "ueRkTqr+IdIX+52WwAe2/Q=="),
                Arguments.of("café_€_🎉_1", "UgmSn34JHIuN5C+MZ/KNLw=="),
            )
        }

        @JvmStatic
        fun findSimilarCacheKeyCases(): List<Arguments> {
            return listOf(
                Arguments.of("ab~cd?x", "p_parent_6", "YWJ+Y2Q/eA==vojZ+bOliJGp/+jBkxRO0A=="),
                Arguments.of("ab~cd?xy", "p_parent_6", "YWJ+Y2Q/eHk=vojZ+bOliJGp/+jBkxRO0A=="),
                Arguments.of("ab~cd?", "p_parent_6", "YWJ+Y2Q/vojZ+bOliJGp/+jBkxRO0A=="),
                Arguments.of(
                    "r_café_€_🎉",
                    "p_café_€_🎉_44",
                    "cl9jYWbDqV/igqxf8J+OiQ==CTE+Eh/tecinoqS/uF9gqw==",
                ),
                Arguments.of(
                    "r_session_0123456789abcdef0123456789abcdef0123456789abcdef_ab~cd?",
                    "p_parent_6",
                    "cl9zZXNzaW9uXzAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZl9hYn5jZD8=vojZ+bOliJGp/+jBkxRO0A==",
                ),
            )
        }
    }
}
