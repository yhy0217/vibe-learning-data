package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiInternalPaginationData
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.data.SearchSduiContainer
import com.faire.proto.data.SearchSduiContainerRequest
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.search.ContainerType
import com.faire.search.LayoutSDUISearchPageMetric
import com.faire.search.SearchProductsClient
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.ProductSearchResults
import com.faire.search.producers.SearchPageFilteredComponentsSduiV2Producer.Companion.normalizePrimaryGridPageNumber
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@ExtendWith(TestMetricsExtension::class)
internal class SearchProductsSduiV2ProducerTest {
    private val searchClient = mockk<SearchProductsClient>()
    private val settings = mockk<Settings>()
    private val responseProducer = SearchProductsSduiV2ResponseProducer(searchClient, settings)
    private val filteredComponentsProducer = SearchPageFilteredComponentsSduiV2Producer(
        settings = mockk(relaxed = true),
    )
    private val processQueryTextResponse = ProcessQueryTextResponse()
    private val queryProductsRequest = QueryProductsRequest(pageSize = 36L)
    private val filteredQueryProductsRequest = queryProductsRequest.copy(filterKeys = listOf("made_in:US"))
    private val retailerSessionData = mockk<SessionData> {
        every { retailerToken } returns Token.generate<RETAILER>()
    }
    private val dataFetchIdentifiers = DataFetchIdentifiers(
        rootDataFetchId = "root-fetch-id",
        serviceDataFetchId = "service-fetch-id",
    )

    @Test
    fun `response producer calls V2 with default containers for product results`() {
        val expected = SearchProductsSduiV2Response()
        every {
            searchClient.fetchProductsSduiV2(
                processQueryTextResponse = processQueryTextResponse,
                queryProductsRequest = queryProductsRequest,
                dataFetchIdentifiers = dataFetchIdentifiers,
                requestedContainers = SearchProductsSduiV2ResponseProducer.DEFAULT_REQUESTED_CONTAINERS,
            )
        } returns expected

        val response = responseProducer.produces(
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            sessionData = null,
            requestInformation = null,
        )

        assertThat(response).isSameAs(expected)
    }

    @Test
    fun `response producer requests top picks for filtered treatment requests`() {
        givenTopPicksAssignment(true)
        val expected = givenSduiV2Response(
            queryProductsRequest = filteredQueryProductsRequest,
            requestedContainers = SearchProductsSduiV2ResponseProducer.DEFAULT_REQUESTED_CONTAINERS +
                SearchSduiContainerRequest(
                    type = ContainerType.TOP_PICKS,
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
                    ),
                ),
        )

        val response = produceResponse(filteredQueryProductsRequest, retailerSessionData)

        assertThat(response).isSameAs(expected)
    }

    @Test
    fun `response producer skips top picks for filtered control requests`() {
        givenTopPicksAssignment(false)
        val expected = givenSduiV2Response(
            queryProductsRequest = filteredQueryProductsRequest,
            requestedContainers = SearchProductsSduiV2ResponseProducer.DEFAULT_REQUESTED_CONTAINERS,
        )

        val response = produceResponse(filteredQueryProductsRequest, retailerSessionData)

        assertThat(response).isSameAs(expected)
    }

    @Test
    fun `response producer skips top picks and assignment for unfiltered requests`() {
        val expected = givenSduiV2Response(
            queryProductsRequest = queryProductsRequest,
            requestedContainers = SearchProductsSduiV2ResponseProducer.DEFAULT_REQUESTED_CONTAINERS,
        )

        val response = produceResponse(queryProductsRequest, retailerSessionData)

        assertThat(response).isSameAs(expected)
    }

    @Test
    fun `response producer logs a retrieval error when the primary grid is short and not the last page`() {
        val shortPrimaryGrid = SearchProductsSduiV2Response(
            containers = listOf(
                SearchSduiContainer(
                    type = ContainerType.PRIMARY_GRID,
                    products = List(5) { RpcProduct() },
                    sduiPaginationData = SearchProductsRpcSduiInternalPaginationData(pageNumber = 0L, pageCount = 3L),
                ),
            ),
        )
        every {
            searchClient.fetchProductsSduiV2(
                processQueryTextResponse = processQueryTextResponse,
                queryProductsRequest = queryProductsRequest,
                dataFetchIdentifiers = dataFetchIdentifiers,
                requestedContainers = SearchProductsSduiV2ResponseProducer.DEFAULT_REQUESTED_CONTAINERS,
            )
        } returns shortPrimaryGrid

        responseProducer.produces(
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric)
            .withLabels(
                LayoutSDUISearchPageMetric.Labels.ERROR_STAGE withValue
                    LayoutSDUISearchPageMetric.FormatErrorStage.RETRIEVAL,
            )
            .hasCountOf(1)
    }

    @Test
    fun `filtered components producer carries V2 product results`() {
        val expected = SearchProductsSduiV2Response()

        val response = filteredComponentsProducer.produces(
            requestId = "request-id",
            sessionData = null,
            pageTemplate = mockk<PageTemplateSelector.PageTemplateData>(relaxed = true),
            searchProductsSduiV2Response = expected,
            queryProductsRequest = queryProductsRequest,
            processQueryTextResponse = processQueryTextResponse,
            refinementCards = RefinementCardsByPlacement(mapOf()),
        )

        val productSearchResults = response.searchResults as ProductSearchResults
        assertThat(productSearchResults.response).isNull()
        assertThat(productSearchResults.v2Response).isEqualTo(expected)
    }

    @Test
    fun `normalizePrimaryGridPageNumber increments zero-based primary grid page numbers`() {
        val response = SearchProductsSduiV2Response(
            containers = listOf(
                SearchSduiContainer(
                    type = ContainerType.PRIMARY_GRID,
                    sduiPaginationData = SearchProductsRpcSduiInternalPaginationData(pageNumber = 0L),
                ),
                SearchSduiContainer(
                    type = ContainerType.IRRELEVANCE_CAROUSEL,
                    sduiPaginationData = SearchProductsRpcSduiInternalPaginationData(pageNumber = 0L),
                ),
            ),
        )

        val normalized = normalizePrimaryGridPageNumber(
            response = response,
            isOneBasedPageNumber = false,
        )

        assertThat(normalized.containers.single { it.type == ContainerType.PRIMARY_GRID }.sduiPaginationData?.pageNumber)
            .isEqualTo(1L)
        assertThat(normalized.containers.single { it.type == ContainerType.IRRELEVANCE_CAROUSEL }.sduiPaginationData?.pageNumber)
            .isEqualTo(0L)
    }

    @Test
    fun `normalizePrimaryGridPageNumber leaves one-based page numbers unchanged`() {
        val response = SearchProductsSduiV2Response(
            containers = listOf(
                SearchSduiContainer(
                    type = ContainerType.PRIMARY_GRID,
                    sduiPaginationData = SearchProductsRpcSduiInternalPaginationData(pageNumber = 1L),
                ),
            ),
        )

        val normalized = normalizePrimaryGridPageNumber(
            response = response,
            isOneBasedPageNumber = true,
        )

        assertThat(normalized.containers.single().sduiPaginationData?.pageNumber).isEqualTo(1L)
    }

    private fun givenTopPicksAssignment(assigned: Boolean) {
        every {
            settings.getAndRecordAssignment(
                any<RetailerSessionData>(),
                SearchProductPageSettings.PRODUCT_SEARCH_TOP_PICKS_261118,
            )
        } returns assigned
    }

    private fun givenSduiV2Response(
        queryProductsRequest: QueryProductsRequest,
        requestedContainers: List<SearchSduiContainerRequest>,
    ): SearchProductsSduiV2Response {
        val response = SearchProductsSduiV2Response()
        every {
            searchClient.fetchProductsSduiV2(
                processQueryTextResponse = processQueryTextResponse,
                queryProductsRequest = queryProductsRequest,
                dataFetchIdentifiers = dataFetchIdentifiers,
                requestedContainers = requestedContainers,
            )
        } returns response
        return response
    }

    private fun produceResponse(
        queryProductsRequest: QueryProductsRequest,
        sessionData: SessionData?,
    ): SearchProductsSduiV2Response {
        return responseProducer.produces(
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            sessionData = sessionData,
            requestInformation = null,
        )
    }
}
