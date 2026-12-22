package com.faire.catalogs.product_templates

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createProductTemplate
import com.faire.catalogs.products.deleteProductTemplate
import com.faire.catalogs.products.listProductTemplates
import com.faire.catalogs.products.settings.ProductTemplatesSetting.ENABLE_PRODUCT_TEMPLATES_260914
import com.faire.catalogs.products.updateProductTemplate
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TemplateField.SELLING_METHOD
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsProductTemplateActionsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var scenario: BrandWithProductTestScenario

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TEMPLATES_260914, true)
    }

    @AfterEach
    fun tearDown() {
        settingsMutator.writeSingleValue(
            ENABLE_PRODUCT_TEMPLATES_260914,
            ENABLE_PRODUCT_TEMPLATES_260914.metadata.defaultValue,
        )
    }

    @Test
    fun `create, list, update, and delete a template through the real routes`() {
        val created = scenario.brandUser.createProductTemplate(
            productToken = scenario.productToken,
            name = "Footwear PPK",
            includedFields = listOf(SELLING_METHOD),
        ).productTemplate!!

        assertThat(created.name).isEqualTo("Footwear PPK")
        assertThat(created.includedFields).containsExactly(SELLING_METHOD)
        assertThat(scenario.brandUser.listProductTemplates().productTemplates.map { it.name })
            .containsExactly("Footwear PPK")

        val updated = scenario.brandUser.updateProductTemplate(
            token = created.token!!.toToken<PRODUCT_TEMPLATE>(),
            name = "Renamed",
        ).productTemplate!!
        assertThat(updated.name).isEqualTo("Renamed")

        scenario.brandUser.deleteProductTemplate(created.token!!.toToken())
        assertThat(scenario.brandUser.listProductTemplates().productTemplates).isEmpty()
    }
}
