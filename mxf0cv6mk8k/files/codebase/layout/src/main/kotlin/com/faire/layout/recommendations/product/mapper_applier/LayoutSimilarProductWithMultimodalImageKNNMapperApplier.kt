package com.faire.layout.recommendations.product.mapper_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.http.safeExecute
import com.faire.proto.data.SearchServiceClient
import com.faire.proto.data.SearchSimilarProductsWithMultimodalImageKNNRpcRequest
import com.faire.proto.data.SearchSimilarProductsWithMultimodalImageKNNRpcResponse
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.mapper_applier.SimilarProductWithMultimodalImageKNNMapperApplier
import com.faire.search.settings.CoreSearchMultiModalSetting.MULTIMODAL_IMAGE_KNN_PRODUCT_SEARCH_MAX_NUMBER_OF_NEIGHBOURS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_SIMILAR_PRODUCTS = 200

class LayoutSimilarProductWithMultimodalImageKNNMapperApplier(
    private val searchServiceClient: SearchServiceClient,
    private val settings: Settings,
    private val retailer: RecommenderRetailer?,
    private val maxNumResultsFromES: Int?,
    private val requestId: String,
    private val sourceName: String,
) : SimilarProductWithMultimodalImageKNNMapperApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val maxNumProducts = maxNumResultsFromES
            ?: settings.get(MULTIMODAL_IMAGE_KNN_PRODUCT_SEARCH_MAX_NUMBER_OF_NEIGHBOURS)
        return rawEntities.asSequence()
            .flatMap { productToken ->
                searchServiceClient.SearchSimilarProductsWithMultimodalImageKNN()
                    .safeExecute(
                        SearchSimilarProductsWithMultimodalImageKNNRpcRequest(
                            productToken = productToken.id,
                            maxNumResults = maxNumProducts,
                            retailerToken = retailer?.token?.id,
                            sourceName = sourceName,
                            requestId = requestId,
                        ),
                    ) { _, _ ->
                        SearchSimilarProductsWithMultimodalImageKNNRpcResponse(productTokens = listOf())
                    }.productTokens.asSequence().map { it.toToken<PRODUCT>() }
            }
            .distinct()
            .take(maxNumResultsFromES ?: MAX_SIMILAR_PRODUCTS)
            .toList()
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val searchServiceClient: SearchServiceClient,
        private val settings: Settings,
    ) : SimilarProductWithMultimodalImageKNNMapperApplier.Factory {
        override fun create(
            audience: RecommenderRetailer?,
            data: SimilarProductWithMultimodalImageKNNMapperApplier.SimilarProductWithMultimodalImageKNNMapperApplierData,
        ): SimilarProductWithMultimodalImageKNNMapperApplier {
            return LayoutSimilarProductWithMultimodalImageKNNMapperApplier(
                searchServiceClient = searchServiceClient,
                settings = settings,
                retailer = audience,
                maxNumResultsFromES = data.maxNumResultsFromES,
                requestId = data.requestId,
                sourceName = data.sourceName,
            )
        }
    }
}
