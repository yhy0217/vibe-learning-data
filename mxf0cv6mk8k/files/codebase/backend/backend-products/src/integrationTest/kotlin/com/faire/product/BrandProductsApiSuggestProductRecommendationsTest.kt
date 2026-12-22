package com.faire.product

import com.faire.api.isSessionException
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.api.BrandProductsApi
import com.faire.proto.data.Brand
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SuggestProductRecommendationsRequest
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class BrandProductsApiSuggestProductRecommendationsTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setup() {
        brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(0L)
            .setReorderMinimumAmountCents(0L)
            .build()

        brandUser = brandUserTesterFactory.signUp(brandToken = brand.token!!)
    }

    @Test
    fun `returns recommended products for the requesting brand`() {
        val productToken = productBuilderProvider.get().build(brand).token

        val response = brandUser.suggestProductRecommendations()

        assertThat(response.newProducts.single().productToken).isEqualTo(productToken)
    }

    @Test
    fun `a user of a different brand cannot view another brand's product recommendations`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(brandToken = otherBrand.token!!)

        assertThatThrownBy {
            otherBrandUser.api<BrandProductsApi>().suggestProductRecommendations(
                brandToken = brand.token!!.toToken(),
                request = SuggestProductRecommendationsRequest(preorderFilter = PreorderFilter.ALL),
            )
        }.isSessionException()
    }
}
