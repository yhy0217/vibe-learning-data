package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.staging_simulation.SimulateFulfillmentInventorySyncResult
import com.faire.fulfillment.staging_simulation.SimulateFulfillmentInventorySyncService
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncDecisionResolver.SyncDecision
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.proto.SimulateFulfillmentInventorySyncRequest
import com.faire.shipping.proto.SimulatedVendorInventoryItem
import com.faire.shipping.proto.SimulatedVendorInventoryItemResult
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val ON_HAND_QUANTITY = 5L
private const val VENDOR_INVENTORY_ID = "vendor-inventory-id"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentInventorySyncAdminActionValidationTest {
    private val simulateFulfillmentInventorySyncService = mockk<SimulateFulfillmentInventorySyncService>(relaxed = true)
    private val env = FakeEnv()
    private val action = SimulateFulfillmentInventorySyncAdminAction(
        simulateFulfillmentInventorySyncService = simulateFulfillmentInventorySyncService,
        fulfillmentSyncSettingsService = mockk(relaxed = true),
        env = env,
    )

    @Test
    fun `simulateInventorySync rejects malformed requests`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = "not-a-brand-token",
                    items = listOf(
                        SimulatedVendorInventoryItem(productOptionToken = optionToken.id, vendorOnHandQuantity = 1),
                    ),
                ),
            )
        }.isBadRequest("brandToken must be a valid brand token")

        assertThatThrownBy {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = Token.generate<BRAND>().id,
                    items = listOf(
                        SimulatedVendorInventoryItem(productOptionToken = "not-an-option-token", vendorOnHandQuantity = 1),
                    ),
                ),
            )
        }.isBadRequest("productOptionToken must be a valid product option token")

        assertThatThrownBy {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = Token.generate<BRAND>().id,
                    items = listOf(
                        SimulatedVendorInventoryItem(productOptionToken = optionToken.id, vendorOnHandQuantity = 1),
                        SimulatedVendorInventoryItem(productOptionToken = optionToken.id, vendorOnHandQuantity = 2),
                    ),
                ),
            )
        }.isBadRequest("Each productOptionToken may only appear once")

        assertThatThrownBy {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = Token.generate<BRAND>().id,
                    items = listOf(
                        SimulatedVendorInventoryItem(
                            productOptionToken = optionToken.id,
                            vendorOnHandQuantity = 1,
                            exceptionQuantity = 1,
                        ),
                    ),
                ),
            )
        }.isBadRequest("fulfillableQuantity is required when exceptionQuantity is provided")
    }

    @Test
    fun `rejects production`() {
        val request = SimulateFulfillmentInventorySyncRequest(
            brandToken = Token.generate<BRAND>().id,
            items = listOf(
                SimulatedVendorInventoryItem(
                    productOptionToken = Token.generate<PRODUCT_OPTION>().id,
                    vendorOnHandQuantity = 5,
                ),
            ),
        )

        env.of(Env.PRODUCTION) {
            assertThatThrownBy {
                action.simulateInventorySync(request)
            }.isBadRequest("This endpoint is not available in production")
            assertThatThrownBy {
                action.listInventory(Token.generate<BRAND>())
            }.isBadRequest("This endpoint is not available in production")
        }
    }

    @Test
    fun `allows sandbox`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val request = SimulateFulfillmentInventorySyncRequest(
            brandToken = brandToken.id,
            items = listOf(
                SimulatedVendorInventoryItem(
                    productOptionToken = optionToken.id,
                    vendorOnHandQuantity = 5,
                ),
            ),
        )
        env.of(Env.SANDBOX) {
            action.listInventory(brandToken)
            action.simulateInventorySync(request)
        }
    }

    @Test
    fun `reports a multi location write as fulfilled by Faire`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every {
            simulateFulfillmentInventorySyncService.simulate(
                brandToken = brandToken,
                inventoryItemByOptionToken = mapOf(
                    optionToken to InventoryItem(
                        vendorInventoryId = "",
                        sku = null,
                        onHandQuantity = ON_HAND_QUANTITY,
                        committedQuantity = 0L,
                        fulfillableQuantity = null,
                        exceptionQuantity = null,
                    ),
                ),
            )
        } returns SimulateFulfillmentInventorySyncResult(
            writtenDecisionByOptionToken = mapOf(
                optionToken to SyncDecision(
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
                    inventoryLocationToken = Token.generate<INVENTORY_LOCATION>(),
                    onHandQuantity = InventoryQuantity.Quantity.get(ON_HAND_QUANTITY),
                ),
            ),
            vendorInventoryIdByOptionToken = mapOf(optionToken to VENDOR_INVENTORY_ID),
        )

        val response = env.of(Env.SANDBOX) {
            action.simulateInventorySync(
                SimulateFulfillmentInventorySyncRequest(
                    brandToken = brandToken.id,
                    items = listOf(
                        SimulatedVendorInventoryItem(
                            productOptionToken = optionToken.id,
                            vendorOnHandQuantity = ON_HAND_QUANTITY,
                        ),
                    ),
                ),
            )
        }

        assertThat(response.results).containsExactly(
            SimulatedVendorInventoryItemResult(
                productOptionToken = optionToken.id,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                outcome = SimulatedVendorInventoryItemResult.Outcome.FULFILLED_BY_FAIRE,
                faireOnHandQuantity = ON_HAND_QUANTITY,
            ),
        )
    }
}
