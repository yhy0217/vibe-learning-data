package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionData
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandProductSearchProducerTest {
    private val searchBrandProductsClient = mockk<SearchBrandProductsClient>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            bind<SearchBrandProductsClient>().toInstance(searchBrandProductsClient)
        }
    }

    @Inject
    private lateinit var producer: BrandProductSearchProducer

    @Test
    fun `passes request fields to search client and returns its response`() {
        val brandToken = Token.generate<BRAND>()
        val sessionRetailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData> { every { retailerToken } returns sessionRetailerToken }
        val filterKeys = listOf("color:blue")
        val rankingBoost = SearchMakerProductsRequest.RankingBoost(
            referrerProducts = listOf("p_boost"),
        )
        val referrer = SearchRequestReferrer(
            referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
        )
        val expectedResponse = SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(Token.generate<PRODUCT>()),
            paginationData = ResponsePaginationData(
                pageNumber = 2,
                pageSize = 24,
                pageCount = 3,
                totalResults = 50,
            ),
            requestId = "req-id",
            settingsToAssignOnGridView = setOf("setting_a"),
        )
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.BRAND_PRODUCT_SEARCH,
                brandToken = brandToken,
                retailerToken = sessionRetailerToken,
                paginationData = RequestPaginationData(pageNumber = 2L, pageSize = 24L),
                query = "candles",
                category = null,
                requestId = "req-id",
                filterKeys = filterKeys,
                includeSalesPaused = true,
                rankingBoost = rankingBoost,
                returnRetrievalAndRankingDebugInfo = true,
                referrer = referrer,
                returnSettingsToAssignOnGridView = true,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns expectedResponse

        val result = producer.produces(
            brandToken = brandToken,
            sessionData = sessionData,
            pageNumber = 2L,
            pageSize = 24L,
            query = "candles",
            filterKeys = filterKeys,
            rankingBoost = rankingBoost,
            returnRetrievalAndRankingDebugInfo = true,
            referrer = referrer,
            requestId = "req-id",
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.SEARCH,
        )

        assertThat(result).isSameAs(expectedResponse)
    }
}
