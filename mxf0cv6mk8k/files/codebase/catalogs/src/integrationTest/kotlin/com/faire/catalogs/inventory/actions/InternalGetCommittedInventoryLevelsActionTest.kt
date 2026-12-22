package com.faire.catalogs.inventory.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.endpoint.InternalGetCommittedInventoryLevelsAction
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalGetCommittedInventoryLevelsActionTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var action: InternalGetCommittedInventoryLevelsAction

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        firstOptionToken = testScenario.product.options.first().token!!.toToken()

        val secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(testScenario.brand)
        secondOptionToken = secondProduct.options.first().token!!.toToken()

        orderInventoryTestUtils.resetCommittedUnits(firstOptionToken, committedUnits = 4)
        orderInventoryTestUtils.resetCommittedUnits(secondOptionToken, committedUnits = 7)
    }

    @Test
    fun `returns the committed units held for each requested product option`() {
        val response = getCommittedInventoryLevels(firstOptionToken, secondOptionToken)

        assertThat(response).isEqualTo(
            mapOf(
                firstOptionToken to InventoryQuantity.Quantity(4),
                secondOptionToken to InventoryQuantity.Quantity(7),
            ),
        )
    }

    private fun getCommittedInventoryLevels(
        vararg productOptionTokens: Token<PRODUCT_OPTION>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val response = action.InternalGetCommittedInventoryLevels(
            InternalGetCommittedInventoryLevelsRequest(
                productOptionTokens = productOptionTokens.map { it.id },
            ),
        )

        return response.committedUnitsByProductOptionToken.entries.associate { (productOptionToken, committed) ->
            productOptionToken.toToken<PRODUCT_OPTION>() to committed.toData()
        }
    }
}
