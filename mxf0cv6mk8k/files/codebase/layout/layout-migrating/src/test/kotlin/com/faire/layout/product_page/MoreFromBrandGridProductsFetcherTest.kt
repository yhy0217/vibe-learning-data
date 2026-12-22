package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_page.ProductPageMiniShopLayoutHelper.Companion.MORE_FROM_BRAND_MAX_RESULTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.PDP_MORE_FROM_BRAND
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val CANDIDATE_SET_ID = "candidate_set_id"
private const val REQUEST_ID = "request_id"
private val PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class MoreFromBrandGridProductsFetcherTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val productPageLayoutHelper = mockk<ProductPageMiniShopLayoutHelper>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val settings = mockk<Settings>()

    private val fetcher = MoreFromBrandGridProductsFetcher(
        productPageLayoutHelper = productPageLayoutHelper,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        impressionsRecorder = impressionsRecorder,
        settings = settings,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val testRetailerToken = Token.generate<RETAILER>()

    @Test
    fun `fetches through the layout helper outside the search migration`() {
        every { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns false
        stubHelper()

        val result = fetcher.fetch(makeContext(), PRODUCT_CONTAINER_DEFINITION)

        assertThat(result!!.map { it.token }).containsExactly("p_fbt".toToken(), "p_co_purchase".toToken())
        assertThat(result.map { it.impressionId }).containsExactly("impression_fbt", "impression_co_purchase")
        assertThat(result.map { it.postSlottingCandidateSetId }).containsExactly(CANDIDATE_SET_ID, null)
        verify(exactly = 0) {
            searchRecommendedProductsClient.getMoreFromBrandProducts(any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `fetches through the layout helper when logged out`() {
        stubHelper()

        val result = fetcher.fetch(makeContext(hasRetailerSession = false), PRODUCT_CONTAINER_DEFINITION)

        assertThat(result!!.map { it.token }).containsExactly("p_fbt".toToken(), "p_co_purchase".toToken())
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) }
    }

    @Test
    fun `fetches through search in the search migration`() {
        every { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns true
        val searchProducts = List(3) { ProductForEnrichment(token = "p_$it".toToken(), impressionId = "candidate_$it") }
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = testRetailerToken.id,
                brandToken = brandToken.id,
                anchorProductTokens = listOf(productToken.id),
                requestId = REQUEST_ID,
                maxNumResults = MORE_FROM_BRAND_MAX_RESULTS,
                surface = PDP_MORE_FROM_BRAND,
                productContainerDefinition = PRODUCT_CONTAINER_DEFINITION,
            )
        } returns ProductRecommendationResponse(
            requestId = REQUEST_ID,
            rpcProducts = searchProducts.map { it.toProto() },
            postSlottingCandidateSetId = CANDIDATE_SET_ID,
        )

        val result = fetcher.fetch(makeContext(), PRODUCT_CONTAINER_DEFINITION)

        assertThat(result).isEqualTo(searchProducts.map { it.copy(postSlottingCandidateSetId = CANDIDATE_SET_ID) })
    }

    @Test
    fun `returns no candidate set ids when search returns no candidate set`() {
        every { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns true
        val searchProducts = List(2) { ProductForEnrichment(token = "p_$it".toToken(), impressionId = "candidate_$it") }
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(any(), any(), any(), any(), any(), any(), any())
        } returns ProductRecommendationResponse(
            requestId = REQUEST_ID,
            rpcProducts = searchProducts.map { it.toProto() },
            postSlottingCandidateSetId = null,
        )

        val result = fetcher.fetch(makeContext(), PRODUCT_CONTAINER_DEFINITION)

        assertThat(result).isEqualTo(searchProducts)
    }

    @Test
    fun `returns null in the search migration when the context has no brand`() {
        every { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns true

        assertThat(fetcher.fetch(makeContext(hasBrand = false), PRODUCT_CONTAINER_DEFINITION)).isNull()
    }

    @Test
    fun `returns null when the context has no product`() {
        assertThat(fetcher.fetch(makeContext(productIdentifier = null), PRODUCT_CONTAINER_DEFINITION)).isNull()
    }

    @Test
    fun `forwards expandCandidatePool to the layout helper`() {
        every { settings.get(any<RetailerSessionData>(), MFB_SEARCH_MIGRATION_260707) } returns false
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(
                productToken = productToken,
                brandToken = brandToken,
                retailerToken = testRetailerToken,
                requestId = REQUEST_ID,
                maxResults = MORE_FROM_BRAND_MAX_RESULTS,
                expandCandidatePool = false,
            )
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_default".toToken()),
            postSlottingCandidateSetIdByProductToken = mapOf(),
        )
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(
                productToken = productToken,
                brandToken = brandToken,
                retailerToken = testRetailerToken,
                requestId = REQUEST_ID,
                maxResults = MORE_FROM_BRAND_MAX_RESULTS,
                expandCandidatePool = true,
            )
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_expanded".toToken()),
            postSlottingCandidateSetIdByProductToken = mapOf(),
        )
        every { impressionsRecorder.generateImpressionId() } returns "impression_id"

        val defaultResult = fetcher.fetch(makeContext(), PRODUCT_CONTAINER_DEFINITION)
        val expandedResult = fetcher.fetch(makeContext(), PRODUCT_CONTAINER_DEFINITION, expandCandidatePool = true)

        assertThat(defaultResult!!.map { it.token }).containsExactly("p_default".toToken())
        assertThat(expandedResult!!.map { it.token }).containsExactly("p_expanded".toToken())
    }

    private fun stubHelper() {
        every {
            productPageLayoutHelper.searchMoreFromBrandRecommendations(any(), any(), any(), any(), any(), any())
        } returns MoreFromBrandRecommendations(
            productTokens = listOf("p_fbt".toToken(), "p_co_purchase".toToken()),
            postSlottingCandidateSetIdByProductToken = mapOf("p_fbt" to CANDIDATE_SET_ID),
        )
        every { impressionsRecorder.generateImpressionId() } returnsMany listOf("impression_fbt", "impression_co_purchase")
    }

    private fun makeContext(
        productIdentifier: String? = productToken.id,
        hasRetailerSession: Boolean = true,
        hasBrand: Boolean = true,
    ): LayoutCompilerContext = mockk {
        every { identifier } returns productIdentifier
        every { sessionData } returns mockk(relaxed = true) {
            every { retailerToken } returns if (hasRetailerSession) testRetailerToken else null
        }
        every { brand } returns if (hasBrand) LayoutBrand(token = brandToken.id) else null
        every { retailerTokenOptional } returns if (hasRetailerSession) testRetailerToken else null
        every { requestId } returns REQUEST_ID
    }
}
