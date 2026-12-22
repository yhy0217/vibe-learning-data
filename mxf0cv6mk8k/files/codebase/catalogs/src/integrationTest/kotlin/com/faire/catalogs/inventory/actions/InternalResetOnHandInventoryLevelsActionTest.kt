package com.faire.catalogs.inventory.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.endpoint.InternalResetOnHandInventoryLevelsAction
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest.OptionInventory
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.Product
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
internal class InternalResetOnHandInventoryLevelsActionTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var action: InternalResetOnHandInventoryLevelsAction

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandToken: Token<BRAND>
    private lateinit var firstProduct: Product
    private lateinit var secondProduct: Product
    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandToken = testScenario.brandToken
        firstProduct = testScenario.product
        secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(testScenario.brand)

        firstOptionToken = firstProduct.options.first().token!!.toToken()
        secondOptionToken = secondProduct.options.first().token!!.toToken()

        seedInventory(firstOptionToken)
        seedInventory(secondOptionToken)
    }

    @Test
    fun `resets options spanning multiple products in a single call`() {
        action.InternalResetOnHandInventoryLevels(
            request = InternalResetOnHandInventoryLevelsRequest(
                idempotenceToken = "i_multi_product",
                inventoryUpdates = listOf(
                    optionInventory(firstOptionToken, onHand = 7),
                    optionInventory(secondOptionToken, onHand = 11),
                ),
            ),
        )

        withInventory(firstOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(7)
        }
        withInventory(secondOptionToken) { quantities ->
            assertThat(quantities.onHand).isQuantity(11)
        }
    }

    private fun optionInventory(productOptionToken: Token<PRODUCT_OPTION>, onHand: Long): OptionInventory {
        return OptionInventory(
            productOptionToken = productOptionToken.id,
            onHand = InventoryQuantity.Quantity(onHand).toProto(),
        )
    }

    private fun seedInventory(productOptionToken: Token<PRODUCT_OPTION>) {
        action.InternalResetOnHandInventoryLevels(
            request = InternalResetOnHandInventoryLevelsRequest(
                idempotenceToken = "i_seed_$productOptionToken",
                inventoryUpdates = listOf(optionInventory(productOptionToken, onHand = 10)),
            ),
        )
    }

    private fun withInventory(
        productOptionToken: Token<PRODUCT_OPTION>,
        block: (quantities: OptionInventoryQuantities) -> Unit,
    ) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
