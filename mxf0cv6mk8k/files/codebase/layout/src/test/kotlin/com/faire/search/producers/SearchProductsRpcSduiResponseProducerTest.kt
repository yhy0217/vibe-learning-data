package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchProductsClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SearchProductsRpcSduiResponseProducerTest {
    private val searchClient = mockk<SearchProductsClient>()
    private val producer = SearchProductsRpcSduiResponseProducer(searchClient)
    private val processQueryTextResponse = ProcessQueryTextResponse()
    private val queryProductsRequest = QueryProductsRequest(pageSize = 36L)
    private val dataFetchIdentifiers = DataFetchIdentifiers(
        rootDataFetchId = "root-fetch-id",
        serviceDataFetchId = "service-fetch-id",
    )

    @Test
    fun `sends the caller's product container definition to search`() {
        val productContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
        )
        val expected = SearchProductsRpcSduiResponse()
        every {
            searchClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse,
                requestId = "request-id",
                returnSettingsToAssignOnResultsView = true,
                queryProductsRequest = queryProductsRequest.copy(productContainerDefinition = productContainerDefinition),
                dataFetchIdentifiers = dataFetchIdentifiers,
            )
        } returns expected

        val response = producer.produces(
            requestId = "request-id",
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            requestInformation = null,
            sessionData = null,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            productContainerDefinition = productContainerDefinition,
        )

        assertThat(response).isSameAs(expected)
    }

    @Test
    fun `does not call search for brand results`() {
        val response = producer.produces(
            requestId = "request-id",
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            requestInformation = null,
            sessionData = null,
            resultType = SearchPageResultType.BRAND_RESULTS,
        )

        assertThat(response).isNull()
    }
}
