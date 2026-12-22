package com.faire.catalogs.brand_product_tags

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.BatchUpdateTestScenario
import com.faire.catalogs.products.createBrandProductTag
import com.faire.catalogs.products.getAllBrandProductTags
import com.faire.catalogs.products.getAssociatedBrandProductTags
import com.faire.catalogs.products.submitBatchProductUpdate
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.BrandProductTag
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
internal class CatalogsProductApiBatchUpdateBrandProductTagsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    @RunJobs
    fun `patches brand product tags when patchProductTags == true`() {
        val (product, originalBrandProductTags) = createProductAndBrandProductTags(listOf("tag-1", "tag-2"))

        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product.token,
                        patchProductTags = true,
                        productTags = listOf(
                            originalBrandProductTags.first(),
                            BrandProductTag(
                                name = "tag-3",
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertBrandProductTags(product.token!!.toToken(), "tag-1", "tag-3")
    }

    @Test
    @RunJobs
    fun `batch update with shared new tag creates tag once and applies to all products`() {
        val productOne = productBuilderProvider.get().build(brand)
        val productTwo = productBuilderProvider.get().build(brand)
        val newTagName = "shared-new-tag"

        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = productOne.token,
                        patchProductTags = true,
                        productTags = listOf(BrandProductTag(name = newTagName)),
                    ),
                    ProductUpdate(
                        token = productTwo.token,
                        patchProductTags = true,
                        productTags = listOf(BrandProductTag(name = newTagName)),
                    ),
                ),
            ),
        )

        assertBrandProductTags(productOne.token!!.toToken(), newTagName)
        assertBrandProductTags(productTwo.token!!.toToken(), newTagName)
        assertThat(
            brandUser.getAllBrandProductTags(
                query = newTagName,
            ).brandProductTags.map { it.name },
        ).containsExactly(newTagName)
    }

    @Test
    @RunJobs
    fun `does not patch brand product tags when patchProductTags == false`() {
        val (product) = createProductAndBrandProductTags(listOf("tag-1", "tag-2"))

        brandUser.submitBatchProductUpdate(
            request = SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product.token,
                        patchProductTags = false,
                    ),
                ),
            ),
        )

        assertBrandProductTags(product.token!!.toToken(), "tag-1", "tag-2")
    }

    private fun assertBrandProductTags(productToken: Token<PRODUCT>, vararg tagNames: String) {
        assertThat(
            brandUser.getAssociatedBrandProductTags(
                productToken = productToken,
            ).brandProductTags.map { it.name },
        ).containsExactly(*tagNames)
    }

    private fun createProductAndBrandProductTags(
        tagNames: List<String>,
    ): Pair<Product, List<BrandProductTag>> {
        val product = productBuilderProvider.get()
            .build(brand)

        val brandProductTags = brandUser.createBrandProductTag(
            productToken = product.token!!.toToken<PRODUCT>(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                brandToken = brand.token.id,
                tagNames = tagNames,
            ),
        ).brandProductTags

        return product to brandProductTags
    }
}
