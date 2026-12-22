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
import com.faire.settings.SettingsMutator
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
internal class CatalogsProductApiRefreshIndexTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    )

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `synchronous refresh is called for product creation with brand portal source`() {
        val product = brandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(brand.token.id),
        ).product!!

        assertThat(brandUser.getBrandProducts().products.single().token).isEqualTo(product.token)
    }

    @Test
    fun `synchronous refresh is called for product update with brand portal source`() {
        val product = brandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(brand.token.id),
        ).product!!

        val newName = "Updated Product Name"
        val updatedProduct = product.copy(name = newName)
        brandUser.updateProduct(updatedProduct)

        assertThat(brandUser.getBrandProducts().products.single().name).isEqualTo(newName)
    }

    @Test
    fun `synchronous refresh is not called when single product source is not in enabled sources list`() {
        settingsMutator.writeSingleValue(
            setting = ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            value = listOf(Product.CreatedWith.BULK_PRODUCT_EDITOR),
        )

        brandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(brand.token.id),
        ).product!!

        assertThat(brandUser.getBrandProducts().products).isEmpty()
    }

    @Test
    fun `synchronous refresh is called for product deletion with brand portal source`() {
        val product = brandUser.createProduct(
            product = productBuilderProvider.get().getDraftProduct(brand.token.id),
        ).product!!

        // Verify product exists in search index after creation
        assertThat(brandUser.getBrandProducts().products.single().token).isEqualTo(product.token)

        brandUser.deleteProduct(product.token!!)

        // Verify product is removed from search index after deletion
        assertThat(brandUser.getBrandProducts().products).isEmpty()
    }
}
