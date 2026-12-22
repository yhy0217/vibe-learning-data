package com.faire.catalogs.brand_product_tags

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.deleteBrandProductTagAssociation
import com.faire.catalogs.products.getAllBrandProductTags
import com.faire.catalogs.products.getAssociatedBrandProductTags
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CatalogsDeleteBrandProductTagActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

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
    fun `should delete brand product tag association and the tag after no association is left`() {
        val tagToken = brandUserTester.createBrandProductTag(
            productToken = product.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1"),
            ),
        ).brandProductTags.single().token!!

        val product2 = productBuilderProvider.get().build(brand)
        brandUserTester.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1"),
            ),
        ).brandProductTags.single().token!!

        // brand has only one tag and one association for each product
        assertThat(brandUserTester.getAllBrandProductTags().brandProductTags).hasSize(1)
        assertThat(brandUserTester.getAssociatedBrandProductTags(product.token!!.toToken()).brandProductTags).hasSize(1)
        assertThat(brandUserTester.getAssociatedBrandProductTags(product2.token!!.toToken()).brandProductTags).hasSize(1)

        brandUserTester.deleteBrandProductTagAssociation(
            productToken = product.token!!.toToken(),
            brandProductTagToken = tagToken.toToken(),
        )

        // brand has only one tag and one association for product 2
        assertThat(brandUserTester.getAllBrandProductTags().brandProductTags).hasSize(1)
        assertThat(brandUserTester.getAssociatedBrandProductTags(product.token!!.toToken()).brandProductTags).isEmpty()
        assertThat(brandUserTester.getAssociatedBrandProductTags(product2.token!!.toToken()).brandProductTags).hasSize(1)

        brandUserTester.deleteBrandProductTagAssociation(
            productToken = product2.token!!.toToken(),
            brandProductTagToken = tagToken.toToken(),
        )

        // all the associations are deleted, the tag should be deleted as well
        assertThat(brandUserTester.getAllBrandProductTags().brandProductTags).isEmpty()
        assertThat(brandUserTester.getAssociatedBrandProductTags(product.token!!.toToken()).brandProductTags).isEmpty()
        assertThat(brandUserTester.getAssociatedBrandProductTags(product2.token!!.toToken()).brandProductTags).isEmpty()
    }
}
