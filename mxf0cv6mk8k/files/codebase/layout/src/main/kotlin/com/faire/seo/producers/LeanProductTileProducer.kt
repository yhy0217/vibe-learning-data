package com.faire.seo.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.SearchPageResultType
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.producers.SearchPageProductTilesProducerGraph
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LeanProductTileProducer @Inject constructor(
    private val searchPageProductTilesProducerGraph: SearchPageProductTilesProducerGraph,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produces(
        query: String,
        @Batched(1) filterKeyToCategoryOrTaxonomyDataMap: Map<String, CategoryOrTaxonomyData?>,
        dataFetchIdentifiers: DataFetchIdentifiers,
    ): Map<String, LeanProductTilesWithBrands> {
        return filterKeyToCategoryOrTaxonomyDataMap.mapValues { (relatedFilterKey, categoryOrTaxonomyData) ->
            val searchPageProductTilesData = searchPageProductTilesProducerGraph.produce(
                query = query,
                pageNumber = 1,
                pageSize = 36,
                filterKeys = listOf(categoryOrTaxonomyData?.searchFilterKey ?: relatedFilterKey),
                doQuerySpellCheck = false,
                returnRetrievalAndRankingDebugInfo = false,
                requestId = dataFetchIdentifiers.rootDataFetchId,
                dataFetchIdentifiers = dataFetchIdentifiers,
                referrerType = null,
                inputType = null,
                sessionData = sessionDataProvider.get(),
                imageId = null,
                requestInformation = actionScopedRequestInformation.getIfInScope(),
                resultType = SearchPageResultType.PRODUCT_RESULTS,
            )

            val products = searchPageProductTilesData.searchProductsRpcSduiResponse.gridProducts.shuffled()

            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = products.map { ProductForEnrichment.fromProto(it) },
                productsByRenderingConfig = mapOf(
                    LegacyRenderingConfig.DISCOVER to (products).map { it.token!!.toToken<PRODUCT>() }.distinct()
                        .toList(),
                ),
                displayPage = ComponentDisplayPage.DISCOVER_PAGE,
            )
        }
    }
}
