package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.OnClickEventNames.ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceAtcMiniShopRecommendationServiceTest {

    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val settings = mockk<Settings> {
        every { get(FAIRE_SOURCE_ATC_MINI_SHOP_MAX_RECOMMENDATIONS) } returns 5L
        every { get(FAIRE_SOURCE_ATC_MINI_SHOP_RETRIEVAL_OVER_FETCH_MULTIPLIER) } returns 2L
    }
    private val activeCartedProductTokensFetcher = mockk<ActiveCartedProductTokensFetcher> {
        every { getNonCheckedOutProductTokens(any()) } returns listOf()
    }

    private val service = FaireSourceAtcMiniShopRecommendationService(
        activeCartedProductTokensFetcher = activeCartedProductTokensFetcher,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
    )

    @Test
    fun `resolveGrid returns rpcProducts from search`() {
        val searchRpcProducts = listOf(
            RpcProduct(token = "p_product1", productCandidateId = "candidate_p_product1"),
            RpcProduct(token = "p_product2", productCandidateId = "candidate_p_product2"),
        )
        val productContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = any(),
                productContainerDefinition = productContainerDefinition,
            )
        } returns ProductRecommendationResponse(
            requestId = "search-request-id",
            rpcProducts = searchRpcProducts,
        )

        val result = service.resolveGrid(
            request = GetFaireSourceAtcMiniShopRequest(
                cartToken = "cart-token",
                productTokens = listOf("p_anchor"),
            ),
            retailerToken = "r_retailer".toToken(),
            requestId = "layout-request-id",
        )!!

        assertThat(result.rpcProducts).containsExactlyElementsOf(searchRpcProducts)
        assertThat(result.onClickEventName).isEqualTo("unknown$ATC_MINI_SHOP_FAIRE_SOURCE_PRODUCT_GRID")
        assertThat(result.loggingData.requestId).isEqualTo("layout-request-id")
        assertThat(
            result.loggingData.componentContainerDefinition!!.productContainerDefinition!!.productSurfaceContainer,
        ).isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID)
    }

    @Test
    fun `resolveGrid excludes anchor and carted products from search request`() {
        val retailerToken = "r_retailer".toToken<RETAILER>()
        every {
            activeCartedProductTokensFetcher.getNonCheckedOutProductTokens(retailerToken)
        } returns listOf("p_carted".toToken<PRODUCT>())
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = match {
                    it.toSet() == setOf("p_carted", "p_anchor", "p_second_anchor")
                },
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_ATC_MINI_SHOP_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "search-request-id",
            rpcProducts = listOf(RpcProduct(token = "p_recommendation")),
        )

        val result = service.resolveGrid(
            request = GetFaireSourceAtcMiniShopRequest(
                cartToken = "cart-token",
                productTokens = listOf("p_anchor", "p_second_anchor"),
            ),
            retailerToken = "r_retailer".toToken(),
            requestId = "layout-request-id",
        )

        assertThat(result).isNotNull()
    }

    @Test
    fun `fetchAnchoredRecommendations queries the given surface and drops tokenless products`() {
        val recommended = RpcProduct(token = "p_recommendation")
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = "r_retailer",
                surface = FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST,
                anchorProductTokens = listOf("p_anchor"),
                requestId = "layout-request-id",
                maxNumResults = 7,
                excludedProductTokens = setOf("p_anchor"),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "search-request-id",
            rpcProducts = listOf(recommended, RpcProduct(token = null)),
        )

        assertThat(fetchAnchored(FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST)).containsExactly(recommended)
    }

    @Test
    fun `fetchAnchoredRecommendations returns nothing when search fails`() {
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = any(),
                productContainerDefinition = any(),
            )
        } throws IllegalStateException("search unavailable")

        assertThat(fetchAnchored(FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST)).isEmpty()
    }

    @Test
    fun `resolveGrid returns null when anchor product tokens are empty`() {
        val result = service.resolveGrid(
            request = GetFaireSourceAtcMiniShopRequest(
                cartToken = "cart-token",
                productTokens = listOf(),
            ),
            retailerToken = Token.generate(),
            requestId = "layout-request-id",
        )

        assertThat(result).isNull()
    }

    private fun fetchAnchored(surface: FaireSourceSurface): List<RpcProduct> =
        service.fetchAnchoredRecommendations(
            retailerToken = "r_retailer".toToken(),
            surface = surface,
            anchorProductTokens = listOf("p_anchor"),
            requestId = "layout-request-id",
            maxNumResults = 7,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
}
