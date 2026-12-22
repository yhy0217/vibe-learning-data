package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.EntryName.Companion.SIZE_ENTRY_NAME
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndAdminTestScenario
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class DbBackendProductVariationMapTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandAndAdminTestScenarioFactory: BrandAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(brandAndAdminTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `creating product creates variation map`() {
        val originalProduct = productBuilderProvider.get()
            .setName("some name")
            .withVariations(
                listOf(
                    ProductVariation("size", "small"),
                    ProductVariation("size", "large"),
                ),
            )
            .build(brand)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token!!)
            assertThat(dbProduct.variationMap.brandToken).isEqualTo(dbProduct.brandToken)
            assertThat(dbProduct.variationMap.entries.single { it.name == SIZE_ENTRY_NAME }.valueEntries)
                .hasSize(2)
            with(dbProduct.variationMap.getSpecificEntryValue("size", "small")!!) {
                assertThat(orderIndex).isEqualTo(0)
            }
            with(dbProduct.variationMap.getSpecificEntryValue("size", "large")!!) {
                assertThat(orderIndex).isEqualTo(1)
            }
        }
    }
}
