package com.faire.search

import com.faire.enrichment.products.KeyedRetrievalAndRankingDebugInfo
import com.faire.enrichment.products.RetrievalAndRankingDebugInfoAligner
import com.faire.proto.data.BrandOffFaireQueryRewritingResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiInternalPaginationData
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.data.SearchSduiContainer
import com.faire.proto.search.ContainerType
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.ProductSearchResults

internal data class ProductSearchSduiResponseData(
    val gridProducts: List<RpcProduct>,
    val irrelevantProducts: List<RpcProduct>,
    val brandRelatedProducts: List<RpcProduct>,
    val brandOffFaireQueryRewritingResponse: BrandOffFaireQueryRewritingResponse?,
    val originatingDataFetchId: String?,
    val postSlottingCandidateSetId: String?,
    val cachedRequestId: String?,
    val settingsToAssignOnResultsView: List<String>,
    val retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo?,
    val organicRelevanceClassification: OrganicRelevanceClassification?,
    val paginationData: PaginationData?,
    val suggestedBrandToken: String?,
    val topPicksProducts: List<RpcProduct> = listOf(),
) {
    val isMainGridEmpty: Boolean
        get() = gridProducts.isEmpty() && topPicksProducts.isEmpty()

    val renderedProductTokens: List<String>
        get() = (topPicksProducts + gridProducts + irrelevantProducts).mapNotNull { it.token }

    fun originatingDataFetchV2IdByImpressionId(): Map<String, String> {
        return (topPicksProducts + gridProducts + irrelevantProducts + brandRelatedProducts)
            .originatingDataFetchV2IdByImpressionId()
    }

    fun debugProductKeys(): List<String> {
        return (topPicksProducts + primaryDebugProducts()).debugKeys()
    }

    private fun primaryDebugProducts(): List<RpcProduct> = gridProducts + irrelevantProducts + brandRelatedProducts

    companion object {
        fun from(results: ProductSearchResults): ProductSearchSduiResponseData {
            val v2Response = results.v2Response
            val v1Response = results.response
            return when {
                v1Response != null -> fromV1(v1Response)
                v2Response != null -> fromV2(v2Response)
                else -> error("ProductSearchResults must have either response or v2Response")
            }
        }

        fun fromV1(response: SearchProductsRpcSduiResponse): ProductSearchSduiResponseData {
            return ProductSearchSduiResponseData(
                gridProducts = response.gridProducts,
                irrelevantProducts = response.irrelevantProducts,
                brandRelatedProducts = response.brandRelatedProducts,
                brandOffFaireQueryRewritingResponse = response.brandOffFaireQueryRewritingResponse,
                originatingDataFetchId = response.originatingDataFetchId,
                postSlottingCandidateSetId = response.postSlottingCandidateSetId,
                cachedRequestId = response.cachedRequestId,
                settingsToAssignOnResultsView = response.settingsToAssignOnResultsView,
                retrievalAndRankingDebugInfo = response.retrievalAndRankingDebugInfo,
                organicRelevanceClassification = response.organicRelevanceClassification,
                paginationData = response.paginationData,
                suggestedBrandToken = response.suggestedBrandToken,
            )
        }

        fun fromV2(response: SearchProductsSduiV2Response): ProductSearchSduiResponseData {
            val containersByType = response.containers
                .mapNotNull { container -> container.type?.let { it to container } }
                .toMap()
            val primaryGrid = containersByType[ContainerType.PRIMARY_GRID]
            val irrelevanceCarousel = containersByType[ContainerType.IRRELEVANCE_CAROUSEL]
            val brandRelated = containersByType[ContainerType.BRAND_RELATED]
            val topPicks = containersByType[ContainerType.TOP_PICKS]

            val data = ProductSearchSduiResponseData(
                gridProducts = primaryGrid.productsOrEmpty(),
                irrelevantProducts = irrelevanceCarousel.productsOrEmpty(),
                brandRelatedProducts = brandRelated.productsOrEmpty(),
                brandOffFaireQueryRewritingResponse = response.brandOffFaireQueryRewritingResponse,
                originatingDataFetchId = response.originatingDataFetchId,
                postSlottingCandidateSetId = response.postSlottingCandidateSetId,
                cachedRequestId = response.cachedDataFetchId,
                settingsToAssignOnResultsView = primaryGrid?.settingsToAssignOnResultsView.orEmpty(),
                retrievalAndRankingDebugInfo = primaryGrid?.retrievalAndRankingDebugInfo,
                organicRelevanceClassification = irrelevanceCarousel?.organicRelevanceClassification,
                paginationData = primaryGrid?.sduiPaginationData?.toPaginationData(),
                suggestedBrandToken = brandRelated?.suggestedBrandToken,
                topPicksProducts = topPicks.productsOrEmpty(),
            )
            if (data.topPicksProducts.isEmpty()) return data
            return data.copy(
                retrievalAndRankingDebugInfo = RetrievalAndRankingDebugInfoAligner.mergedTo(
                    sources = listOfNotNull(
                        topPicks.keyedDebugInfo(data.topPicksProducts),
                        primaryGrid.keyedDebugInfo(data.primaryDebugProducts()),
                    ),
                    targetKeys = data.debugProductKeys(),
                ),
            )
        }

        private fun SearchSduiContainer?.productsOrEmpty(): List<RpcProduct> = this?.products.orEmpty()

        private fun SearchSduiContainer?.keyedDebugInfo(
            products: List<RpcProduct>,
        ): KeyedRetrievalAndRankingDebugInfo? {
            val debugInfo = this?.retrievalAndRankingDebugInfo ?: return null
            return KeyedRetrievalAndRankingDebugInfo(debugInfo = debugInfo, keys = products.debugKeys())
        }

        private fun SearchProductsRpcSduiInternalPaginationData.toPaginationData(): PaginationData {
            return PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = pageCount,
                totalResults = totalResults,
            )
        }
    }
}

private fun List<RpcProduct>.debugKeys(): List<String> {
    return mapNotNull { product ->
        RetrievalAndRankingDebugInfoAligner.productKey(product.productCandidateId, product.token)
    }.distinct()
}

internal fun Iterable<RpcProduct>.originatingDataFetchV2IdByImpressionId(): Map<String, String> {
    return mapNotNull { product ->
        val impressionId = product.productCandidateId ?: return@mapNotNull null
        val originatingDataFetchV2Id = product.originatingDataFetchV2Id ?: return@mapNotNull null
        impressionId to originatingDataFetchV2Id
    }.toMap()
}
