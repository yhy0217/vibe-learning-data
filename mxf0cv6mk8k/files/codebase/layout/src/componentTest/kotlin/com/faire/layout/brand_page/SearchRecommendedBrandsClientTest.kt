package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.proto.data.Image
import com.faire.proto.data.SearchRecommendedBrandsWithProductsResponse.Product
import com.faire.search.FakeSearchServiceClientModule
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class SearchRecommendedBrandsClientTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeSearchServiceClientModule)
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var searchRecommendedBrandsClient: SearchRecommendedBrandsClient

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var anchorBrandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        retailerToken = "r_123".toToken()
        anchorBrandToken = "b_123".toToken()
    }

    @Test
    fun `getBrandPageBrandsYouMayLike returns recommended brand tokens`() {
        val recommendedBrands = List(5) { "b_rec_$it".toToken<BRAND>() }
        searchServiceClient.addRecommendedBrands(recommendedBrands)

        val response = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(
            brandTokens = listOf(anchorBrandToken.id),
            retailerToken = retailerToken.id,
            requestId = "test-request-id",
            maxNumResults = 5,
        )

        assertThat(response.requestId).isEqualTo("test-request-id")
        assertThat(response.brandTokens).containsExactlyElementsOf(recommendedBrands.map { it.id })
    }

    @Test
    fun `getBrandPageBrandsYouMayLike limits results to maxNumResults`() {
        val recommendedBrands = List(10) { "b_rec_$it".toToken<BRAND>() }
        searchServiceClient.addRecommendedBrands(recommendedBrands)

        val response = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(
            brandTokens = listOf(anchorBrandToken.id),
            retailerToken = retailerToken.id,
            requestId = "test-request-id",
            maxNumResults = 3,
        )

        assertThat(response.brandTokens).hasSize(3)
    }

    @Test
    fun `getBrandPageBrandsYouMayLike returns empty list when no brands recommended`() {
        val response = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLike(
            brandTokens = listOf(anchorBrandToken.id),
            requestId = "test-empty-request-id",
            maxNumResults = 5,
        )

        assertThat(response.brandTokens).isEmpty()
    }

    @Test
    fun `getBrandPageBrandsYouMayLikeWithProducts returns brands in order with their products`() {
        val firstBrand = "b_rec_1".toToken<BRAND>()
        val secondBrand = "b_rec_2".toToken<BRAND>()
        searchServiceClient.addRecommendedBrands(listOf(firstBrand, secondBrand))
        searchServiceClient.addRecommendedBrandProducts(firstBrand, products("p_1", "p_2", "p_3"))
        searchServiceClient.addRecommendedBrandProducts(secondBrand, products("p_4", "p_5", "p_6"))

        val response = searchRecommendedBrandsClient.getBrandPageBrandsYouMayLikeWithProducts(
            brandTokens = listOf(anchorBrandToken.id),
            retailerToken = retailerToken.id,
            requestId = "test-request-id",
            maxNumResults = 5,
            maxProductsPerBrand = 5,
            minProductsPerBrand = 3,
        )

        assertThat(response.requestId).isEqualTo("test-request-id")
        assertThat(response.brands.map { it.brandToken }).containsExactly(firstBrand.id, secondBrand.id)
        assertThat(response.brands[0].products.map { it.productToken }).containsExactly("p_1", "p_2", "p_3")
        assertThat(response.brands[0].products[0].image).isEqualTo(Image(token = "i_p_1", url = "url_p_1"))
    }

    private fun products(vararg productTokens: String): List<Product> = productTokens.map {
        Product(productToken = it, image = Image(token = "i_$it", url = "url_$it"))
    }
}
