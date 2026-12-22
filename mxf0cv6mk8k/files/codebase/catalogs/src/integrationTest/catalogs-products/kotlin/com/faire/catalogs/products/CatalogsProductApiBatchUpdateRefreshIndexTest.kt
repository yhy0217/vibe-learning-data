package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiBatchUpdateRefreshIndexTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        createProducts()

        products = brandUser.getBrandProducts().products
    }

    @Test
    @RunJobs
    fun `synchronous refresh is called for batch product updates with brand portal source`() {
        val firstProduct = products.first()
        val lastProduct = products.last()

        // Make the last products as the first product and first as the last product
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = lastProduct.token,
                    name = "1 Updated Product",
                    patchName = true,
                ),
                ProductUpdate(
                    token = firstProduct.token,
                    name = "Z Updated Product",
                    patchName = true,
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        val updatedProducts = brandUser.getBrandProducts().products
        val updatedFirstProduct = updatedProducts.first()
        val updatedLastProduct = updatedProducts.last()

        assertThat(firstProduct.token).isEqualTo(updatedLastProduct.token)
        assertThat(updatedFirstProduct.name).isEqualTo("1 Updated Product")

        assertThat(lastProduct.token).isEqualTo(updatedFirstProduct.token)
        assertThat(updatedLastProduct.name).isEqualTo("Z Updated Product")
    }

    @Test
    @RunJobs
    fun `synchronous refresh is not called when source is not in enabled sources list`() {
        settingsMutator.writeSingleValue(
            setting = ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            value = listOf(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT),
        )

        val lastProduct = products.last()

        // Attempt to update the last product's name to be the first product's name
        val firstProductName = "A Updated Product"
        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = lastProduct.token,
                    name = firstProductName,
                    patchName = true,
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        val updatedProducts = brandUser.getBrandProducts().products
        // Verify that the first product's name is incorrectly in the first position
        assertThat(updatedProducts.last().token).isEqualTo(lastProduct.token)
        assertThat(updatedProducts.last().name).isEqualTo(firstProductName)

        // Verify that the first product's name is not changed and the last product's position didn't change to the first
        assertThat(updatedProducts.first().token).isNotEqualTo(products.last().token)
        assertThat(updatedProducts.first().name).isNotEqualTo(firstProductName)
    }

    private fun createProducts() {
        repeat(4) {
            brandUser.createProduct(
                product = productBuilderProvider.get().getDraftProduct(brand.token.id),
            )
        }
    }
}
