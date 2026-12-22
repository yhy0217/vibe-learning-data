package com.faire.catalogs.products

import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsProductWithTaxonomyApiBrandTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `published product created from productBuilder requires a taxonomy type`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)
            .toBrandProductUpdate()
        assertThatThrownBy {
            brandUser.createProduct(
                productBuilderProvider.get()
                    .setLifecycleState(PUBLISHED)
                    .publishWithoutDefaultTaxonomyType()
                    .getDraftProduct(brand.token.id)
                    .toBrandProductUpdate(),
            )
        }.isServiceException(ProductValidationException.Type.TAXONOMY_TYPE_IS_MISSING)
            .hasLocalizedMessageContaining("Product's taxonomy is not provided")

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(taxonomyType = null),
            )
        }.isServiceException(ProductValidationException.Type.TAXONOMY_TYPE_IS_MISSING)
            .hasLocalizedMessageContaining("Product's taxonomy is not provided")
    }
}
