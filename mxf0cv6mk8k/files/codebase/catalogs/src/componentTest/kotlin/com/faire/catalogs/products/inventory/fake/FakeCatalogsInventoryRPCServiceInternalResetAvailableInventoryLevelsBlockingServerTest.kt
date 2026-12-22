package com.faire.catalogs.products.inventory.fake

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.resetAvailableInventory
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsInventoryRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer:
        FakeCatalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer

    @Inject
    @field:Named("CatalogInventoryRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `resetting available inventory emits inventory change event`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        // Set up product option in the fixture
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            brandCode = "test-brand-code",
        )

        // Clear events generated during setup
        eventBus.clearEvents<AvailableInventoryChangeEvent>()

        val requestedAvailableQuantity = 15L
        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken.id,
                    availableQuantity = InventoryQuantity.Quantity(requestedAvailableQuantity).toProto(),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
            .InternalResetAvailableInventoryLevels(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify request was recorded
        val recordedRequest =
            requestRecorder.takeRequests(CatalogsInventoryRPCServiceClient::InternalResetAvailableInventoryLevels)
                .single()
        assertThat(recordedRequest).isEqualTo(request)

        // Verify available inventory change event was emitted
        with(eventBus.takeEvents<AvailableInventoryChangeEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(productOptionToken).isEqualTo(productOptionToken)
            assertThat(availableQuantity).isEqualTo(InventoryQuantity.Quantity(requestedAvailableQuantity))
        }
    }

    @Test
    fun `resetting multiple product options works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken1 = Token.generate<PRODUCT_OPTION>()
        val productOptionToken2 = Token.generate<PRODUCT_OPTION>()

        // Set up product options in the fixture
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken1,
            brandCode = "test-brand-code-1",
        )
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken2,
            brandCode = "test-brand-code-2",
        )

        // Clear events generated during setup
        eventBus.clearEvents<AvailableInventoryChangeEvent>()

        val quantity1 = 25L
        val quantity2 = 35L
        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken1.id,
                    availableQuantity = InventoryQuantity.Quantity(quantity1).toProto(),
                ),
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken2.id,
                    availableQuantity = InventoryQuantity.Quantity(quantity2).toProto(),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
            .InternalResetAvailableInventoryLevels(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify available inventory change events were emitted for both options
        val inventoryEvents = eventBus.takeEvents<AvailableInventoryChangeEvent>()
        assertThat(inventoryEvents).hasSize(2)

        val eventsByOptionToken = inventoryEvents.associateBy { it.productOptionToken }

        with(eventsByOptionToken[productOptionToken1]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.availableQuantity).isEqualTo(InventoryQuantity.Quantity(quantity1))
        }

        with(eventsByOptionToken[productOptionToken2]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.availableQuantity).isEqualTo(InventoryQuantity.Quantity(quantity2))
        }
    }

    @Test
    fun `resetting inventory with untracked quantity works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        // Set up product option in the fixture
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            brandCode = "test-brand-code",
        )

        // Set initial available inventory to a tracked quantity
        serviceEventFixture.resetAvailableInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = InventoryQuantity.Quantity(50L),
        )

        eventBus.clearEvents<AvailableInventoryChangeEvent>()

        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken.id,
                    availableQuantity = InventoryQuantity.Untracked.toProto(),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
            .InternalResetAvailableInventoryLevels(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify available inventory change event was emitted with untracked quantity
        with(eventBus.takeEvents<AvailableInventoryChangeEvent>().single()) {
            assertThat(availableQuantity).isEqualTo(InventoryQuantity.Untracked)
        }
    }

    @Test
    fun `raises error on duplicate product option tokens`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = "po_token"

        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken,
                    availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                ),
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken,
                    availableQuantity = InventoryQuantity.Quantity(420L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
                .InternalResetAvailableInventoryLevels(request)
        }.isBadRequest("Duplicate requests for productOptionToken: $productOptionToken")
    }

    @Test
    fun `raises error on product option token not found`() {
        val brandToken = Token.generate<BRAND>()
        val nonExistentOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = nonExistentOptionToken.id,
                    availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
                .InternalResetAvailableInventoryLevels(request)
        }.isNotFound()
    }

    @Test
    fun `raises error when product option token exists but belongs to different brand`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        // Set up product option for different brand
        serviceEventFixture.createProductOption(
            brandToken = otherBrandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            brandCode = "test-brand-code",
        )

        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken.id,
                    availableQuantity = InventoryQuantity.Quantity(42L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
                .InternalResetAvailableInventoryLevels(request)
        }.isNotFound()
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = listOf(
                InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                    productOptionToken = productOptionToken.id,
                    availableQuantity = InventoryQuantity.Quantity(10L).toProto(),
                ),
            ),
        )

        val testException = RuntimeException("Test exception")
        requestRecorder.throwException(CatalogsInventoryRPCServiceClient::InternalResetAvailableInventoryLevels) { testException }

        assertThatThrownBy {
            catalogsInventoryRPCServiceInternalResetAvailableInventoryLevelsBlockingServer
                .InternalResetAvailableInventoryLevels(request)
        }.isEqualTo(testException)

        // Verify request was still recorded
        val recordedRequests =
            requestRecorder.takeRequests(CatalogsInventoryRPCServiceClient::InternalResetAvailableInventoryLevels)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
