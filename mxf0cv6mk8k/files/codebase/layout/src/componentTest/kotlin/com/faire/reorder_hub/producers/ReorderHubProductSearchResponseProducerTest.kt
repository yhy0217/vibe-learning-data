package com.faire.reorder_hub.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.proto.data.ReorderHubProductSearchRequest
import com.faire.proto.data.ReorderHubProductSearchResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.FakeSearchServiceClientModule
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request-id"

private val DEFAULT_REQUEST = ReorderHubProductSearchRequest(
    requestId = REQUEST_ID,
    query = "candle",
    filterKeys = listOf(),
    paginationData = RequestPaginationData(
        pageNumber = 1,
        pageSize = 60,
    ),
    returnRetrievalAndRankingDebugInfo = false,
    productContainerDefinition = ProductContainerDefinition(
        productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
    ),
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.REORDER_HUB)
internal class ReorderHubProductSearchResponseProducerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(FakeSearchServiceClientModule)
        }
    }

    @Inject
    private lateinit var reorderHubProductSearchResponseProducer: ReorderHubProductSearchResponseProducer

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setup() {
        productTokens = List(10) { Token.generate<PRODUCT>() }
        /**
         * The default arguments to [produceSearchResponse] will produce this request, so we configure it here. Then, we can test that
         * with no changes we get our configured response, and with certain changes we create a different product search request and
         * so get the default empty response.
         */
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = DEFAULT_REQUEST,
            response = ReorderHubProductSearchResponse(rpcProducts = productTokens.map { RpcProduct(token = it.id) }),
        )
    }

    @Test
    fun `returns expected product tokens from search service`() {
        assertThat(produceSearchResponse()).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `includes query in request to search service`() {
        assertThat(produceSearchResponse(query = null)).isEmpty()
        assertThat(produceSearchResponse(query = "goat")).isEmpty()
    }

    @Test
    fun `includes pagination data in request to search service`() {
        assertThat(produceSearchResponse(paginationData = DEFAULT_REQUEST.paginationData!!.copy(pageNumber = 2))).isEmpty()
        assertThat(produceSearchResponse(paginationData = DEFAULT_REQUEST.paginationData!!.copy(pageSize = 10))).isEmpty()
    }

    @Test
    fun `includes debug flag in request to search service`() {
        assertThat(produceSearchResponse(returnRetrievalAndRankingDebugInfo = !DEFAULT_REQUEST.returnRetrievalAndRankingDebugInfo!!))
            .isEmpty()
    }

    @Test
    fun `includes filter keys in request to search service`() {
        assertThat(produceSearchResponse(filterKeys = listOf("brand_token:123"))).isEmpty()
    }

    @Test
    fun `forwards is_due true filter keys to search without rewriting them`() {
        val dueProductTokens = List(3) { Token.generate<PRODUCT>() }
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = DEFAULT_REQUEST.copy(filterKeys = listOf("is_due:true")),
            response = ReorderHubProductSearchResponse(rpcProducts = dueProductTokens.map { RpcProduct(token = it.id) }),
        )

        assertThat(produceSearchResponse(filterKeys = listOf("is_due:true"))).containsExactlyElementsOf(dueProductTokens)
    }

    private fun produceSearchResponse(
        query: String? = DEFAULT_REQUEST.query,
        filterKeys: List<String> = DEFAULT_REQUEST.filterKeys,
        paginationData: RequestPaginationData = DEFAULT_REQUEST.paginationData!!,
        returnRetrievalAndRankingDebugInfo: Boolean = DEFAULT_REQUEST.returnRetrievalAndRankingDebugInfo!!,
    ): List<Token<PRODUCT>> {
        return reorderHubProductSearchResponseProducer
            .produces(REQUEST_ID, query, filterKeys, paginationData, returnRetrievalAndRankingDebugInfo)
            .rpcProducts
            .map { it.token!!.toToken() }
    }
}
