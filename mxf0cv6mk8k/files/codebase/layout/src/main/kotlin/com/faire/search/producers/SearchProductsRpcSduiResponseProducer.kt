package com.faire.search.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchProductsClient
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class SearchProductsRpcSduiResponseProducer @Inject constructor(
    private val searchClient: SearchProductsClient,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse,
        queryProductsRequest: QueryProductsRequest,
        requestInformation: RequestInformation?,
        sessionData: SessionData?,
        resultType: SearchPageResultType,
        productContainerDefinition: ProductContainerDefinition? = null,
    ): SearchProductsRpcSduiResponse? {
        if (resultType != SearchPageResultType.PRODUCT_RESULTS) {
            return null
        }

        val response = searchClient.fetchProductsSdui(
            processQueryTextResponse = processQueryTextResponse,
            requestId = requestId,
            returnSettingsToAssignOnResultsView = true,
            queryProductsRequest = queryProductsRequest.copy(productContainerDefinition = productContainerDefinition),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = response.gridProducts.size,
            responsePageNumber = response.paginationData?.pageNumber,
            responsePageCount = response.paginationData?.pageCount,
            queryProductsRequest = queryProductsRequest,
            sessionData = sessionData,
            requestInformation = requestInformation,
        )
        return response
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class RequestId
