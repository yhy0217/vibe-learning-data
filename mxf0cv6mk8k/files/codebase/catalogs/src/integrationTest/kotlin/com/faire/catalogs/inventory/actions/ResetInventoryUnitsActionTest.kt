package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.endpoint.ResetInventoryUnitsAction
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.InventoryQuantity as QuantityProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ResetInventoryUnitsActionTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    @Inject
    private lateinit var resetInventoryUnitsAction: ResetInventoryUnitsAction

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productOption: ProductOption

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        product = testScenario.product
        productOption = product.options.first()

        brandToken = testScenario.brand.token
        productToken = product.token!!.toToken()
        productOptionToken = productOption.token!!.toToken()

        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 10L))

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(+10)
        }
    }

    @Test
    fun `verify input verification for RPC call`() {
        val completeRequest = ResetInventoryUnitsRequest(
            idempotenceToken = "i_000",
            productToken = productToken.id,
            quantities = mapOf(
                productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    committed = InventoryQuantity.Quantity(+10).toProto(),
                    onHand = InventoryQuantity.Quantity(+10).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(idempotenceToken = null),
            )
        }.isBadRequest("idempotenceToken")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(idempotenceToken = ""),
            )
        }.isBadRequest("idempotenceToken")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(productToken = null),
            )
        }.isBadRequest("productToken")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(productToken = ""),
            )
        }.isBadRequest("productToken")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(productToken = "po_nope"),
            )
        }.isBadRequest("po_nope is not a valid PRODUCT token")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(quantities = completeRequest.quantities.mapKeys { "" }),
            )
        }.isBadRequest("productOption")
        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(quantities = completeRequest.quantities.mapKeys { "p_invalid" }),
            )
        }.isBadRequest("p_invalid is not a valid PRODUCT_OPTION token")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(
                    quantities = completeRequest.quantities.mapValues {
                        ResetInventoryUnitsRequest.Quantity(committed = null, onHand = null)
                    },
                ),
            )
        }.isBadRequest("Must specify at least onHand or committed for $productOptionToken")

        assertThatThrownBy {
            resetInventoryUnitsAction.ResetInventoryUnits(
                request = completeRequest.copy(
                    quantities = completeRequest.quantities.mapValues {
                        ResetInventoryUnitsRequest.Quantity(committed = QuantityProto(type = QuantityProto.Type.UNTRACKED))
                    },
                ),
            )
        }.isBadRequest("quantities[$productOptionToken].committed must be a [InventoryQuantity.Quantity] if present")
    }

    @Test
    fun `RPC can reset inventory for a product`() {
        // verify initial state
        brandUser.updateOnHandInventories(mapOf(productOptionToken.id to 0L))

        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(0L)
            assertThat(quantities.onHand).isQuantity(0L)
        }

        resetInventoryUnitsAction.ResetInventoryUnits(
            request = ResetInventoryUnitsRequest(
                idempotenceToken = "i_000",
                productToken = productToken.id,
                quantities = mapOf(
                    productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                        committed = InventoryQuantity.Quantity(+10).toProto(),
                        onHand = InventoryQuantity.Quantity(+10).toProto(),
                    ),
                ),
            ),
        )

        // verify reset
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+10)
            assertThat(quantities.onHand).isQuantity(+10)
        }

        resetInventoryUnitsAction.ResetInventoryUnits(
            request = ResetInventoryUnitsRequest(
                idempotenceToken = "i_001",
                productToken = productToken.id,
                quantities = mapOf(
                    productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                        onHand = InventoryQuantity.Untracked.toProto(),
                    ),
                ),
            ),
        )

        // verify reset
        withInventory { quantities ->
            assertThat(quantities.committed).isQuantity(+10)
            assertThat(quantities.onHand).isUntracked()
        }
    }

    private fun withInventory(block: (quantities: OptionInventoryQuantities) -> Unit) {
        val quantities = transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, setOf(productOptionToken))
                .getValue(productOptionToken)
        }
        block(quantities)
    }
}
