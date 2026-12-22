package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
import com.faire.search.QueryProductsRequestData
import com.faire.search.TestSearchServiceClient
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchProductTilesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles returns for logged out users`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        val response = anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            GetSearchPageProductTilesRequest(
                query = "test",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 1),
            ),
        )

        assertThat(response).isNotNull()
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles throws for logged in users`() {
        val retailerUser = retailerUserTesterFactory.create()

        assertThatThrownBy {
            retailerUser.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = "test",
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 1),
                ),
            )
        }.isForbidden()
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles throws when required inputs aren't provided`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    paginationData = RequestPaginationData(pageNumber = 0),
                ),
            )
        }.isBadRequest("Missing pageSize")

        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
                GetSearchPageProductTilesRequest(
                    query = "test",
                ),
            )
        }.isBadRequest("Missing pageNumber")
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles is 1 based page number`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "test",
                paginationData = RequestPaginationData(pageNumber = 0, pageSize = 5),
            ),
        )

        assertThat(
            TestErrorAppender.removeMessagesContaining("1-based page number must be a positive number"),
        ).isTrue()
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles forward all request parameters to search service`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "test",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
            ),
        )

        with(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("test")
            val transformationResult = processQueryTextResponse!!.queryTransformationResults.single()
            assertThat(transformationResult.queryTransformationType).isEqualTo(QueryTransformationType.SPELL_CHECK)

            assertThat(queryProductsRequest!!.query).isEqualTo("test")
            assertThat(queryProductsRequest!!.pageNumber).isEqualTo(1)
            assertThat(queryProductsRequest!!.pageSize).isEqualTo(5)
            assertThat(queryProductsRequest!!.filterKeys).isEmpty()
            assertThat(queryProductsRequest!!.isOneBasedPageNumber).isTrue()
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isTrue()
            assertThat(queryProductsRequest!!.returnRetrievalAndRankingDebugInfo).isFalse()
            assertThat(queryProductsRequest!!.enableBrandOffFaireQueryRewrite).isTrue()

            assertThat(requestId).isNotNull()
        }
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles logs impression requests`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)

        val products = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val mainGridImpressionIds = products.map { impressionsRecorder.generateImpressionId() }
        val productContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
        )

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf("inferred_key", "filter_key"),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
        )

        searchServiceClient.overrideProcessQueryTextInferredFilterKeys(
            query = "query_placeholder",
            inferredFilterKeys = listOf("inferred_key"),
        )

        // do not record impression for dark reads
        actionScopedRequestInformationProvider.withPerfDarkReadHeader {
            anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
                request = GetSearchPageProductTilesRequest(
                    query = "query_placeholder",
                    filterKeys = listOf("filter_key"),
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
                    productContainerDefinition = productContainerDefinition,
                ),
            )
        }
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getProductImpressions()).isEmpty()

        val pageOneRequestId = anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "query_placeholder",
                filterKeys = listOf("filter_key"),
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
                productContainerDefinition = productContainerDefinition,
            ),
        ).requestId

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 1,
                    pageSize = 3,
                    filterKeys = listOf("inferred_key", "filter_key"),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    rawUserQueryText = "query_placeholder",
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                ),
            )

            assertThat(requestId).isEqualTo(pageOneRequestId)
            assertThat(retailerToken).isNull()
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainers).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(productContainerVariants).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY.name)
        }

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
        )

        searchServiceClient.overrideProcessQueryTextInferredFilterKeys(
            query = "query_placeholder",
            inferredFilterKeys = listOf(),
        )

        val pageTwoRequestId = anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "query_placeholder",
                filterKeys = listOf(),
                paginationData = RequestPaginationData(pageNumber = 2, pageSize = 3),
                productContainerDefinition = productContainerDefinition,
            ),
        ).requestId

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 2,
                    pageSize = 3,
                    filterKeys = listOf(),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    rawUserQueryText = "query_placeholder",
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                ),
            )

            assertThat(requestId).isEqualTo(pageTwoRequestId)
            assertThat(retailerToken).isNull()
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainers).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(productContainerVariants).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY.name)
        }

        assertThat(
            TestErrorAppender.removeMessagesContaining("No product impression was recorded for product with impression ID"),
        ).isFalse()
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.map { it.impressionId }).containsAll(mainGridImpressionIds)
        assertThat(productImpressions).allMatch { it.productSurfaceContainer == SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS }
        assertThat(productImpressions).allMatch { it.productContainerVariant == PRODUCT_CONTAINER_VARIANT_EMPTY }
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles logs product search cache impression`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val mainGridImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(mainGridImpressionId),
            cachedRequestId = "cached_request_id",
        )

        val expectedRequestId = anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "query_placeholder",
                filterKeys = listOf(),
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        ).requestId

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 1,
                    pageSize = 3,
                    filterKeys = listOf(),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    rawUserQueryText = "query_placeholder",
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                ),
            )

            assertThat(requestId).isEqualTo(expectedRequestId)
            assertThat(retailerToken).isNull()
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isEqualTo("cached_request_id")
            assertThat(productSurfaceContainers).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(productContainerVariants).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY.name)
        }

        assertThat(
            TestErrorAppender.removeMessagesContaining("No product impression was recorded for product with impression ID"),
        ).isFalse()
        with(impressionTester.getProductImpressions().single()) {
            assertThat(impressionId).isEqualTo(mainGridImpressionId)
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles records ANDROID_APP_FUNCTION referrer and containerName`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val impressionId = impressionsRecorder.generateImpressionId()
        val containerName = "android_app_function_search"

        searchServiceClient.overrideProductsForQuery(
            query = "candles",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionId),
        )

        anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                query = "candles",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 1),
                containerName = containerName,
                referrerType = SearchRequestReferrer.SearchRequestReferrerType.ANDROID_APP_FUNCTION,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request).referrer).isEqualTo(
                SearchRequestReferrer(
                    referrerType = SearchRequestReferrer.SearchRequestReferrerType.ANDROID_APP_FUNCTION,
                ),
            )
            assertThat(requestId).isNotNull()
        }

        with(impressionTester.getProductImpressions().single()) {
            assertThat(this.containerName).isEqualTo(containerName)
            assertThat(this.impressionId).isEqualTo(impressionId)
            assertThat(this.requestId).isEqualTo(impressionRequest.requestId)
        }
    }

    @Test
    fun `apiLoggedOutFetchSearchPageProductTiles uses the brand name as query when brandToken is set`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Candles", initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "Acme Candles",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = anonymousUserTester.apiLoggedOutFetchSearchPageProductTiles(
            request = GetSearchPageProductTilesRequest(
                brandToken = brand.token.id,
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 2),
            ),
        )

        assertThat(response.productTiles).isNotEmpty()
        with(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()!!) {
            assertThat(queryProductsRequest!!.query).isEqualTo("Acme Candles")
            assertThat(queryProductsRequest!!.filterKeys).isEmpty()
        }
        assertThat(searchServiceClient.getAllPreviousSearchProductsRequests()).hasSize(1)
    }
}
