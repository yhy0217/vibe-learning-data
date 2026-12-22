package com.faire.catalogs.products.inventory.fake

import com.faire.api.ApiException
import com.faire.api.isNotFound
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.inventory.createBrandInventoryLocation
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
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
internal class FakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServerTest {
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
    private lateinit var catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer: FakeCatalogsInventoryRPCServiceResetInventoryUnitsBlockingServer

    @Inject
    @field:Named("CatalogInventoryRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `resetting inventory emits on hand and commited inventory change events`() {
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

        serviceEventFixture.createBrandInventoryLocation(brandToken)

        // Set initial inventory
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken1,
            onHandQuantity = InventoryQuantity.Quantity(100L),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken2,
            onHandQuantity = InventoryQuantity.Quantity(200L),
        )

        // Clear events generated during setup
        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()
        eventBus.clearEvents<LocationCommittedInventoryChangeEvent>()

        val resetOnHandQuantity1 = 40L
        val resetCommittedQuantity1 = 20L
        val resetOnHandQuantity2 = 80L
        val resetCommittedQuantity2 = 50L
        val request = ResetInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            quantities = mapOf(
                productOptionToken1.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(resetOnHandQuantity1).toProto(),
                    committed = InventoryQuantity.Quantity(resetCommittedQuantity1).toProto(),
                ),
                productOptionToken2.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(resetOnHandQuantity2).toProto(),
                    committed = InventoryQuantity.Quantity(resetCommittedQuantity2).toProto(),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify inventory change events were emitted for both options
        val onHandEvents = eventBus.takeEvents<LocationOnHandInventoryChangeEvent>()
        assertThat(onHandEvents).hasSize(2)

        val onHandEventsByOptionToken = onHandEvents.associateBy { it.productOptionToken }

        with(onHandEventsByOptionToken[productOptionToken1]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.onHandQuantity).isEqualTo(InventoryQuantity.Quantity(resetOnHandQuantity1))
        }

        with(onHandEventsByOptionToken[productOptionToken2]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.onHandQuantity).isEqualTo(InventoryQuantity.Quantity(resetOnHandQuantity2))
        }

        // Verify committed inventory change events were emitted for both options
        val committedEvents = eventBus.takeEvents<LocationCommittedInventoryChangeEvent>()
        assertThat(committedEvents).hasSize(2)

        val committedEventsByOptionToken = committedEvents.associateBy { it.productOptionToken }

        with(committedEventsByOptionToken[productOptionToken1]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.committedQuantity).isEqualTo(InventoryQuantity.Quantity(resetCommittedQuantity1))
        }
        with(committedEventsByOptionToken[productOptionToken2]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.committedQuantity).isEqualTo(InventoryQuantity.Quantity(resetCommittedQuantity2))
        }
    }

    @Test
    fun `resetting inventory to untracked works correctly`() {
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

        serviceEventFixture.createBrandInventoryLocation(brandToken)

        // Set initial tracked inventory
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(100L),
        )

        // Clear events generated during setup
        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        val request = ResetInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            quantities = mapOf(
                productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Untracked.toProto(),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify inventory change event was emitted with untracked quantity
        with(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(productOptionToken).isEqualTo(productOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Untracked)
        }
    }

    @Test
    fun `resetting inventory for non-existent product option throws exception`() {
        val productToken = Token.generate<PRODUCT>()
        val nonExistentOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = ResetInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            quantities = mapOf(
                nonExistentOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(10L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)
        }.isNotFound("Product option $nonExistentOptionToken not found in product options")
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = ResetInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            quantities = mapOf(
                productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(10L).toProto(),
                ),
            ),
        )

        val testException = RuntimeException("Test exception")
        requestRecorder.throwException(CatalogsInventoryRPCServiceClient::ResetInventoryUnits) { testException }

        assertThatThrownBy {
            catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)
        }.isEqualTo(testException)

        // Verify request was still recorded
        val recordedRequests = requestRecorder.takeRequests(CatalogsInventoryRPCServiceClient::ResetInventoryUnits)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }

    @Test
    fun `request validation throws exception for missing idempotence token`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = ResetInventoryUnitsRequest(
            idempotenceToken = null,
            productToken = productToken.id,
            quantities = mapOf(
                productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(10L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)
        }.isInstanceOf(ApiException::class.java).hasMessageContaining("idempotenceToken")
    }

    @Test
    fun `request validation throws exception for missing product token`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = ResetInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = null,
            quantities = mapOf(
                productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                    onHand = InventoryQuantity.Quantity(10L).toProto(),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceResetInventoryUnitsBlockingServer.ResetInventoryUnits(request)
        }.isInstanceOf(ApiException::class.java).hasMessageContaining("productToken")
    }
}
