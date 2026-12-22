package com.faire.products.inventory

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.getProductFromV2ApiInV1Format
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class ProductOptionAvailableUnitsWireFilterIntegrationTest {
    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithInventoryProductTestScenario.Factory

    private lateinit var scenario: BrandWithInventoryProductTestScenario

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `when a retailer gets a product, availableUnits is populated correctly`() {
        val optionsByToken = scenario.retailerUser.getProductFromV2ApiInV1Format(scenario.product.token!!)
            .options
            .associateBy { it.token }

        assertThat(optionsByToken.getValue(scenario.availableProductOption.token).availableUnits).isEqualTo(10L)
        assertThat(optionsByToken.getValue(scenario.unavailableProductOption.token).availableUnits).isNull()
        assertThat(optionsByToken.getValue(scenario.oversoldProductOption.token).availableUnits).isEqualTo(-10L)
    }
}
