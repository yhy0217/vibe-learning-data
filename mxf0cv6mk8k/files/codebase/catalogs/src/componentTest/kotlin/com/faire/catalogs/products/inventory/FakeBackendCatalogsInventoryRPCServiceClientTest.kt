package com.faire.catalogs.products.inventory

import com.faire.api.ApiException
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.catalogs.proto.ProductCreationSource as ProductCreationSourceProto
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

@TagProductArea(ProductArea.INVENTORY)
internal class FakeBackendCatalogsInventoryRPCServiceClientTest {
    @Test
    fun `internal reset updates fake store state`() {
        val store = FakeBackendCatalogsInventoryStore.createForTests()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val brandToken = Token.generate<BRAND>().id
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        val response = fakeClient.InternalResetAvailableInventoryLevels().executeBlocking(
            InternalResetAvailableInventoryLevelsRequest(
                brandToken = brandToken,
                inventoryUpdates = listOf(
                    InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                        productOptionToken = productOptionToken,
                        availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                    ),
                ),
            ),
        )

        assertThat(response).isNotNull()
        assertThat(fakeClient.getAvailableQuantity(productOptionToken)).isEqualTo(42L)
        assertThat(fakeClient.hasAvailableQuantity(productOptionToken)).isTrue()
        assertThat(fakeClient.getAvailableInventoryUpdateRequestCount()).isEqualTo(1)
        assertThat(fakeClient.getLastInventoryUpdateChangeSource()).isNull()
    }

    @Test
    fun `configured failure is thrown before state mutation`() {
        val store = FakeBackendCatalogsInventoryStore.createForTests()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val brandToken = Token.generate<BRAND>().id
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val failure = IllegalStateException("boom")
        fakeClient.setInventoryAvailableUpdateException(failure)

        assertThatThrownBy {
            fakeClient.InternalResetAvailableInventoryLevels().executeBlocking(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken,
                    inventoryUpdates = listOf(
                        InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                        ),
                    ),
                ),
            )
        }.isSameAs(failure)

        assertThat(fakeClient.getAvailableInventoryUpdateRequestCount()).isEqualTo(0)
        assertThat(fakeClient.getAllAvailableQuantities()).isEmpty()
    }

    @Test
    fun `request validation runs before configured failure injection`() {
        val store = FakeBackendCatalogsInventoryStore()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val brandToken = Token.generate<BRAND>().id
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val failure = IllegalStateException("boom")
        fakeClient.setInventoryAvailableUpdateException(failure)

        assertThatThrownBy {
            fakeClient.InternalResetAvailableInventoryLevels().executeBlocking(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken,
                    inventoryUpdates = listOf(
                        InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            availableQuantity = null,
                        ),
                    ),
                ),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("availableQuantity must be provided")

        assertThat(fakeClient.getAvailableInventoryUpdateRequestCount()).isEqualTo(0)
        assertThat(fakeClient.getAllAvailableQuantities()).isEmpty()
    }

    @Test
    fun `unsupported availableQuantity proto type is rejected`() {
        val store = FakeBackendCatalogsInventoryStore()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val brandToken = Token.generate<BRAND>().id
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        assertThatThrownBy {
            fakeClient.InternalResetAvailableInventoryLevels().executeBlocking(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken,
                    inventoryUpdates = listOf(
                        InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            availableQuantity = ProtoInventoryQuantity(
                                type = ProtoInventoryQuantity.Type.TYPE_UNKNOWN,
                                quantity = 42L,
                            ),
                        ),
                    ),
                ),
            )
        }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Unsupported type")

        assertThat(fakeClient.getAvailableInventoryUpdateRequestCount()).isEqualTo(0)
        assertThat(fakeClient.getAllAvailableQuantities()).isEmpty()
    }

    @Test
    fun `invalid changeSource is rejected before state mutation`() {
        val store = FakeBackendCatalogsInventoryStore()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val brandToken = Token.generate<BRAND>().id
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        assertThatThrownBy {
            fakeClient.InternalResetAvailableInventoryLevels().executeBlocking(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandToken,
                    inventoryUpdates = listOf(
                        InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                        ),
                    ),
                    changeSource = ProductCreationSourceProto(
                        createdBy = Product.CreatedBy.BRAND,
                    ),
                ),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("ProductCreationSource.createdWith is required")

        assertThat(fakeClient.getAvailableInventoryUpdateRequestCount()).isEqualTo(0)
        assertThat(fakeClient.getAllAvailableQuantities()).isEmpty()
    }

    @Test
    fun `internal on-hand reset updates fake store state`() {
        val store = FakeBackendCatalogsInventoryStore.createForTests()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        val response = fakeClient.InternalResetOnHandInventoryLevels().executeBlocking(
            InternalResetOnHandInventoryLevelsRequest(
                idempotenceToken = "i_fake_store_state",
                inventoryUpdates = listOf(
                    InternalResetOnHandInventoryLevelsRequest.OptionInventory(
                        productOptionToken = productOptionToken,
                        onHand = InventoryQuantity.Quantity(42L).toProto(),
                    ),
                ),
            ),
        )

        assertThat(response).isNotNull()
        assertThat(fakeClient.getOnHandQuantity(productOptionToken)).isEqualTo(42L)
        assertThat(fakeClient.hasOnHandQuantity(productOptionToken)).isTrue()
        assertThat(fakeClient.getLastInventoryUpdateChangeSource()).isNull()
    }

    @Test
    fun `on-hand configured failure is thrown before state mutation`() {
        val store = FakeBackendCatalogsInventoryStore.createForTests()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val failure = IllegalStateException("boom")
        fakeClient.setInventoryAvailableUpdateException(failure)

        assertThatThrownBy {
            fakeClient.InternalResetOnHandInventoryLevels().executeBlocking(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_on_hand_configured_failure",
                    inventoryUpdates = listOf(
                        InternalResetOnHandInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            onHand = InventoryQuantity.Quantity(42L).toProto(),
                        ),
                    ),
                ),
            )
        }.isSameAs(failure)

        assertThat(fakeClient.hasOnHandQuantity(productOptionToken)).isFalse()
    }

    @Test
    fun `on-hand request validation runs before configured failure injection`() {
        val store = FakeBackendCatalogsInventoryStore()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val failure = IllegalStateException("boom")
        fakeClient.setInventoryAvailableUpdateException(failure)

        assertThatThrownBy {
            fakeClient.InternalResetOnHandInventoryLevels().executeBlocking(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_on_hand_validation_first",
                    inventoryUpdates = listOf(),
                ),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("inventoryUpdates must not be empty")
    }

    @Test
    fun `on-hand invalid changeSource is rejected before state mutation`() {
        val store = FakeBackendCatalogsInventoryStore()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        assertThatThrownBy {
            fakeClient.InternalResetOnHandInventoryLevels().executeBlocking(
                InternalResetOnHandInventoryLevelsRequest(
                    idempotenceToken = "i_on_hand_bad_change_source",
                    inventoryUpdates = listOf(
                        InternalResetOnHandInventoryLevelsRequest.OptionInventory(
                            productOptionToken = productOptionToken,
                            onHand = InventoryQuantity.Quantity(42L).toProto(),
                        ),
                    ),
                    changeSource = ProductCreationSourceProto(
                        createdBy = Product.CreatedBy.BRAND,
                    ),
                ),
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("ProductCreationSource.createdWith is required")

        assertThat(fakeClient.hasOnHandQuantity(productOptionToken)).isFalse()
    }

    @Test
    fun `manual state manipulation helpers support test setup`() {
        val store = FakeBackendCatalogsInventoryStore.createForTests()
        val fakeClient = FakeBackendCatalogsInventoryRPCServiceClient.createForTests(store)

        fakeClient.setAvailableQuantity(productOptionToken = "po_1", availableQuantity = 5L)
        fakeClient.setAvailableQuantity(productOptionToken = "po_2", availableQuantity = null)

        assertThat(fakeClient.getAllAvailableQuantities())
            .containsEntry("po_1", 5L)
            .containsEntry("po_2", null)

        fakeClient.clearAvailableQuantities()

        assertThat(fakeClient.getAllAvailableQuantities()).isEmpty()
    }

    @Test
    fun `state restoration clears configured inventory update failure`() {
        val store = FakeBackendCatalogsInventoryStore()
        val failure = IllegalStateException("boom")
        store.setInventoryUpdateException(failure)

        val capturedState = store.captureState()

        store.restoreState(capturedState)

        assertThat(store.getInventoryUpdateException()).isNull()
    }
}
