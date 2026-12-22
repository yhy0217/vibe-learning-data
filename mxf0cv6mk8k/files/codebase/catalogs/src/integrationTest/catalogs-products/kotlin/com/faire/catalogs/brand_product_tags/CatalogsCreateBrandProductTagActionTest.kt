package com.faire.catalogs.brand_product_tags

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.getAssociatedBrandProductTags
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CatalogsCreateBrandProductTagActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var product: Product
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `should create brand product tag`() {
        val newTagName = "first-tag"
        val newBrandProductTag = brandUserTester.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf(newTagName),
            ),
        ).brandProductTags.single()

        // checks that the return new brand product tag has the same name as the one created
        assertThat(newBrandProductTag.name).isEqualTo(newTagName)

        // checks that the brand product tag was created
        assertThat(
            brandUserTester.getAssociatedBrandProductTags(product.token!!.toToken())
                .brandProductTags.single().name,
        ).isEqualTo(newTagName)
    }
}
