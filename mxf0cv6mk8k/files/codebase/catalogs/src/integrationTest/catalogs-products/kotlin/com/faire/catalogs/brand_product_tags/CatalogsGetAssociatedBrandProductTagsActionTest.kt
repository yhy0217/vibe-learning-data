package com.faire.catalogs.brand_product_tags

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.getAssociatedBrandProductTags
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.CreateBrandProductTagRequest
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
internal class CatalogsGetAssociatedBrandProductTagsActionTest {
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
    private lateinit var product: Product
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `should get associated brand product tags`() {
        brandUserTester.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-b", "tag-c"),
            ),
        ).brandProductTags

        val product2 = productBuilderProvider.get().build(brand)
        brandUserTester.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-c", "tag-d", "tag-a"),
            ),
        ).brandProductTags

        // only returns tags associated with the product 1
        assertThat(
            brandUserTester.getAssociatedBrandProductTags(
                productToken = product.token!!.toToken(),
            ).brandProductTags.map { it.name },
        ).containsExactly("tag-b", "tag-c")

        // only returns tags associated with the product 2
        assertThat(
            brandUserTester.getAssociatedBrandProductTags(
                productToken = product2.token!!.toToken(),
            ).brandProductTags.map { it.name },
        ).containsExactly("tag-a", "tag-c", "tag-d")
    }

    @Test
    fun `should throw not found when trying to getting associated tags of a product that the brand does not own`() {
        val brand2 = brandBuilderProvider.get().build()
        val product2 = productBuilderProvider.get().build(brand2)

        assertThatThrownBy {
            brandUserTester.getAssociatedBrandProductTags(
                productToken = product2.token!!.toToken(),
            ).brandProductTags
        }.isNotFound()
    }
}
