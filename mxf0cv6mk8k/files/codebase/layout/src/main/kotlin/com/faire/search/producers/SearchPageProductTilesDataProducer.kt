package com.faire.search.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.search.QueryCorrection
import com.faire.search.toQueryCorrection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchPageProductTilesDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        searchProductsRpcSduiResponse: SearchProductsRpcSduiResponse?,
        queryProductsRequest: QueryProductsRequest,
        processQueryTextResponse: ProcessQueryTextResponse,
    ): SearchPageProductTilesData {
        requireNotNull(searchProductsRpcSduiResponse) {
            "SearchPageProductTilesProducerGraph only supports generating product tiles"
        }

        return SearchPageProductTilesData(
            searchProductsRpcSduiResponse = searchProductsRpcSduiResponse,
            queryProductsRequest = queryProductsRequest,
            queryCorrection = processQueryTextResponse.toQueryCorrection(),
        )
    }

    companion object {
        data class SearchPageProductTilesData(
            val searchProductsRpcSduiResponse: SearchProductsRpcSduiResponse,
            val queryProductsRequest: QueryProductsRequest,
            val queryCorrection: QueryCorrection?,
        )
    }
}
