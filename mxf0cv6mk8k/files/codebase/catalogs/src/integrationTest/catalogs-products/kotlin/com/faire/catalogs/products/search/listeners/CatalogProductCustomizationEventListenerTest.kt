package com.faire.catalogs.products.search.listeners

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogProductCustomizationEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES, listOf())

        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUserTester
        brandProductSearchIndexWork.reset()
    }

    @RunJobs
    @Test
    fun `deactivating a product customization records a refresh`() {
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    fieldName = "Engraving",
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        val productWithCustomization = brandUserTester.getProduct(productToken)
        brandProductSearchIndexWork.reset()

        brandUserTester.updateProduct(
            productWithCustomization.copy(
                customizations = listOf(
                    productWithCustomization.customizations.single().copy(active = false),
                ),
            ),
        )

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }
}
