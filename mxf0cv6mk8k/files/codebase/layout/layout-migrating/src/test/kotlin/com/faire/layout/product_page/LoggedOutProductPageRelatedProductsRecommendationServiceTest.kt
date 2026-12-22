package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RpcProduct
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private const val ANCHOR_PRODUCT_TOKEN = "p_anchor"
private const val ANCHOR_BRAND_TOKEN = "b_anchor"
private const val REQUEST_ID = "request_id"
private const val ROBOT_PAGE_SIZE = 6
private const val VISITOR_PAGE_SIZE = 70
private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LoggedOutProductPageRelatedProductsRecommendationServiceTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val faireDirectFetcher = mockk<FaireDirectNonExpiredByUserSessionAndBrandFetcher>()
    private val sessionData = mockk<SessionData>(relaxed = true) {
        every { isLoggedOut } returns true
        every { isRobot } returns true
    }
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns sessionData
    }
    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    private val service = LoggedOutProductPageRelatedProductsRecommendationService(
        sessionDataProvider = sessionDataProvider,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        faireDirectNonExpiredByUserSessionAndBrandFetcher = faireDirectFetcher,
        stringTranslator = NoopStringTranslator(),
    )

    init {
        every {
            faireDirectFetcher.singleNonExpiredByUserSessionAndBrand(any(), any(), any())
        } returns null
        every { context.sessionData } returns sessionData
        every { context.identifier } returns ANCHOR_PRODUCT_TOKEN
        every { context.product } returns
            LayoutProduct(token = ANCHOR_PRODUCT_TOKEN, brandToken = ANCHOR_BRAND_TOKEN)
        every { context.requestId } returns REQUEST_ID
        every { context.requestInformation } returns mockk {
            every { platformId } returns "web"
        }
    }

    @Test
    fun `returns the similar products candidate set with the carousel`() {
        val rpcProducts = stubSimilarProducts(count = 5, pageSize = ROBOT_PAGE_SIZE)

        val carousel = service.resolveCarousel(context)!!

        assertThat(carousel.rpcProducts).isEqualTo(rpcProducts)
        assertThat(carousel.mainText).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
        assertThat(carousel.productTokens).containsExactlyElementsOf(rpcProducts.map { it.token })
        assertThat(carousel.onClickEventName).isEqualTo("web$LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL")
        assertThat(carousel.postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `returns null when the carousel has too few products`() {
        stubSimilarProducts(count = 4, pageSize = ROBOT_PAGE_SIZE)

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `returns null for a logged in session`() {
        every { sessionData.isLoggedOut } returns false
        every { context.requestInformation } answers {
            error("request information should not be read for logged-in sessions")
        }

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `returns null when the product page has no identifier`() {
        every { context.identifier } returns null

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `returns null when the request has no request id`() {
        every { context.requestId } returns null

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `returns null when a visitor has a non-expired Faire Direct relationship with the brand`() {
        every { sessionData.isRobot } returns false
        every {
            faireDirectFetcher.singleNonExpiredByUserSessionAndBrand(
                userSessionToken = any(),
                brandToken = ANCHOR_BRAND_TOKEN.toToken<BRAND>(),
                reason = BrandRelationship.Reason.ELEVATE,
            )
        } returns BrandRelationship(brandToken = ANCHOR_BRAND_TOKEN)

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `keeps the carousel when the Faire Direct relationship is deleted`() {
        every { sessionData.isRobot } returns false
        every {
            faireDirectFetcher.singleNonExpiredByUserSessionAndBrand(
                userSessionToken = any(),
                brandToken = ANCHOR_BRAND_TOKEN.toToken<BRAND>(),
                reason = BrandRelationship.Reason.ELEVATE,
            )
        } returns BrandRelationship(brandToken = ANCHOR_BRAND_TOKEN, deleted = true)
        stubSimilarProducts(count = 5, pageSize = VISITOR_PAGE_SIZE)

        assertThat(service.resolveCarousel(context)).isNotNull()
    }

    @Test
    fun `requests the full page size for non-robot visitors`() {
        every { sessionData.isRobot } returns false
        val rpcProducts = stubSimilarProducts(count = 5, pageSize = VISITOR_PAGE_SIZE)

        assertThat(service.resolveCarousel(context)!!.rpcProducts).isEqualTo(rpcProducts)
    }

    private fun stubSimilarProducts(count: Int, pageSize: Int): List<RpcProduct> {
        val rpcProducts = List(count) { RpcProduct(token = "p_$it", productCandidateId = "candidate_$it") }
        every {
            searchRecommendedProductsClient.getSimilarProductsFromOtherBrands(
                brandToken = ANCHOR_BRAND_TOKEN,
                requestId = REQUEST_ID,
                maxNumResults = pageSize,
                anchorProductToken = ANCHOR_PRODUCT_TOKEN,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_SIMILAR_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = REQUEST_ID,
            rpcProducts = rpcProducts,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
        return rpcProducts
    }
}
