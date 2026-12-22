package com.faire.layout.product_page

import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutComposerHelper
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutServiceSetting.SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private const val MAX_SIMILAR_PRODUCTS = 10
private val PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PRODUCTS_YOU_MIGHT_ALSO_LIKE,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageSimilarProductsRecommendationServiceTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true) {
        every { isLoggedOut } returns false
    }
    private val context = mockk<LayoutCompilerContext>(relaxed = true) {
        every { sessionData } returns retailerSessionData
        every { identifier } returns "p_anchor"
        every { retailerTokenOptional } returns "r_retailer".toToken()
        every { product } returns LayoutProduct(token = "p_anchor", brandToken = "b_anchor")
        every { requestId } returns "request_id"
    }

    private val service = ProductPageSimilarProductsRecommendationService(
        settings = settings,
        env = mockk<Env> {
            every { isStagingOrPrerelease } returns false
        },
        layoutComposerHelper = mockk<LayoutComposerHelper> {
            every { hasRelationship(any(), any()) } returns false
            every { isFaireDirectLinkOrBrandPreviewing() } returns false
        },
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        layoutEntitiesProvider = layoutEntitiesProvider,
        shouldShowVerticalImageChecker = mockk(relaxed = true),
    )

    @Before
    fun setUp() {
        every { settings.get(retailerSessionData, SIMILAR_PRODUCTS_GRID_PRODUCT_COUNT_260217) } returns
            MAX_SIMILAR_PRODUCTS
    }

    @Test
    fun `returns the similar products candidate set with the grid`() {
        val rpcProducts = List(5) { RpcProduct(token = "p_$it", productCandidateId = "candidate_$it") }
        stubSimilarProducts(rpcProducts)

        val grid = service.resolveGrid(context, PRODUCT_CONTAINER_DEFINITION)

        assertThat(grid!!.rpcProducts).isEqualTo(rpcProducts)
        assertThat(grid.postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `returns no grid when there are too few products`() {
        stubSimilarProducts(List(2) { RpcProduct(token = "p_$it", productCandidateId = "candidate_$it") })

        val grid = service.resolveGrid(context, PRODUCT_CONTAINER_DEFINITION)

        assertThat(grid).isNull()
    }

    private fun stubSimilarProducts(rpcProducts: List<RpcProduct>) {
        every {
            searchRecommendedProductsClient.getSimilarProductsFromOtherBrands(
                retailerToken = "r_retailer",
                brandToken = "b_anchor",
                requestId = "request_id",
                maxNumResults = MAX_SIMILAR_PRODUCTS,
                anchorProductToken = "p_anchor",
                productContainerDefinition = PRODUCT_CONTAINER_DEFINITION,
            )
        } returns ProductRecommendationResponse(
            requestId = "request_id",
            rpcProducts = rpcProducts,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        every { layoutEntitiesProvider.getLayoutProductsByRpcProducts(rpcProducts) } returns
            rpcProducts.associateWith { LayoutProduct(token = it.token) }
    }
}
