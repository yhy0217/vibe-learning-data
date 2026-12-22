package com.faire.catalogs.brand_product_tags

import com.faire.api.isMultipleNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.getBrandProductTagsForProducts
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.GetBrandProductTagsForProductsResponse
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CatalogsGetBrandProductTagsForProductsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `should get associated brand product tags for products`() {
        brandUserTester.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-2", "tag-1"),
            ),
        ).brandProductTags
        val product2 = productBuilderProvider.get().build(brand)
        brandUserTester.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1", "tag-3"),
            ),
        ).brandProductTags

        // only returns tags associated with product, when only its product token is provided
        assertProductTagsInResponse(
            productTokenAndTags = brandUserTester.getBrandProductTagsForProducts(
                productTokens = listOf(product.token!!.toToken()),
            ).productTokensAndTags,
            expectedProductToken = product.token!!,
            expectedProductTagNames = listOf("tag-1", "tag-2"),
        )

        // returns tags associated with both products, when both product tokens are provided
        val productTokensAndTags = brandUserTester.getBrandProductTagsForProducts(
            productTokens = listOf(product.token!!.toToken(), product2.token!!.toToken()),
        ).productTokensAndTags

        assertProductTagsInResponse(
            productTokenAndTags = productTokensAndTags,
            expectedProductToken = product.token!!,
            expectedProductTagNames = listOf("tag-1", "tag-2"),
        )
        assertProductTagsInResponse(
            productTokenAndTags = productTokensAndTags,
            expectedProductToken = product2.token!!,
            expectedProductTagNames = listOf("tag-1", "tag-3"),
        )
    }

    @Test
    fun `should throw not found when trying to get associated tags of a product that the brand does not own`() {
        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)

        assertThatThrownBy {
            brandUserTester.getBrandProductTagsForProducts(
                productTokens = listOf(product2.token!!.toToken()),
            )
        }.isMultipleNotFound("Products not found")
    }

    private fun assertProductTagsInResponse(
        productTokenAndTags: List<GetBrandProductTagsForProductsResponse.ProductTokenAndTags>,
        expectedProductToken: String,
        expectedProductTagNames: List<String>,
    ) {
        assertThat(productTokenAndTags.single { it.productToken == expectedProductToken }.tags.map { it.name })
            .containsExactly(*expectedProductTagNames.toTypedArray())
    }
}
