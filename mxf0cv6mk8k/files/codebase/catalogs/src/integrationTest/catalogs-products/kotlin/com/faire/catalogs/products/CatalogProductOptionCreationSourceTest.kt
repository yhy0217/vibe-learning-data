package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductOptionCreationSourceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productCreationSourceTestUtils: CatalogProductCreationSourceTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `creating product through brand portal records creation source`() {
        val product = productBuilderProvider.get().setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .getDraftProduct(brand.token.id)

        val createdProduct = brandUserTester.createProduct(product).product!!

        val source = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserTester.getOwnerToken(),
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )
        assertThat(productCreationSourceTestUtils.findForProduct(createdProduct.token!!)).isEqualTo(source)
        assertThat(productCreationSourceTestUtils.findForProductOption(createdProduct.options.single().token!!))
            .isEqualTo(source)
    }

    @Test
    @RunJobs
    fun `creating new options by updating product through brand portal records creation source`() {
        val product = productBuilderProvider.get().setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .getDraftProduct(brand.token.id)

        val createdProduct = brandUserTester.createProduct(product).product!!
        val productWithNewOption = createdProduct.copy(
            variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("colour", listOf("red", "blue")))),
            options = listOf(
                createdProduct.options.single().copy(
                    variations = listOf(ProductVariation("colour", "red")),
                ),
                createdProduct.options.single().copy(
                    token = null,
                    variations = listOf(ProductVariation("colour", "blue")),
                ),
            ),
        )

        val updatedProduct = brandUserTester.updateProduct(productWithNewOption).product!!

        val source = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUserTester.getOwnerToken(),
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        )

        assertThat(productCreationSourceTestUtils.findForProduct(updatedProduct.token!!)).isEqualTo(source)
        assertThat(productCreationSourceTestUtils.findForProductOption(updatedProduct.options.first().token!!))
            .isEqualTo(source)
        assertThat(productCreationSourceTestUtils.findForProductOption(updatedProduct.options.last().token!!))
            .isEqualTo(source)
    }
}
