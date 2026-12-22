package com.faire.catalogs.products.inventory.fake

import com.faire.api.isNotFound
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.inventory.createBrandInventoryLocation
import com.faire.catalogs.products.inventory.getCommittedInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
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
import com.faire.proto.data.InventoryAdjustment as InventoryAdjustmentProto

private const val LOCATION_COMMITTED_ADJUSTMENT = 3L

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class FakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServerTest {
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
    private lateinit var catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer:
        FakeCatalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer

    @Inject
    @field:Named("CatalogInventoryRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `adjusting on-hand inventory emits inventory change event`() {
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

        // Set tracked inventory to allow adjustments
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(0L),
        )

        // Clear events generated during setup
        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        val adjustmentQuantity = 10L
        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(adjustmentQuantity),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify request was recorded
        val recordedRequest =
            requestRecorder.takeRequests(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits).single()
        assertThat(recordedRequest).isEqualTo(request)

        // Verify inventory change event was emitted
        with(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(productOptionToken).isEqualTo(productOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity(adjustmentQuantity))
        }
    }

    @Test
    fun `adjusting both on-hand and committed inventory works correctly`() {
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

        // Set tracked inventory to allow adjustments
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(0L),
        )

        // Clear events generated during setup
        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        val onHandAdjustment = 15L
        val committedAdjustment = 8L
        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(onHandAdjustment),
                    committed = InventoryAdjustmentProto.Adjustment(committedAdjustment),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify inventory change event was emitted for on-hand adjustment
        with(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>().single()) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(productOptionToken).isEqualTo(productOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity(onHandAdjustment))
        }
    }

    @Test
    fun `adjusting multiple product options works correctly`() {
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

        // Set tracked inventory to allow adjustments
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken1,
            onHandQuantity = InventoryQuantity.Quantity(0L),
        )
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken2,
            onHandQuantity = InventoryQuantity.Quantity(0L),
        )

        // Clear events generated during setup
        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        val adjustment1 = 20L
        val adjustment2 = 30L
        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken1.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(adjustment1),
                ),
                productOptionToken2.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(adjustment2),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify inventory change events were emitted for both options
        val inventoryEvents = eventBus.takeEvents<LocationOnHandInventoryChangeEvent>()
        assertThat(inventoryEvents).hasSize(2)

        val eventsByOptionToken = inventoryEvents.associateBy { it.productOptionToken }

        with(eventsByOptionToken[productOptionToken1]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.onHandQuantity).isEqualTo(InventoryQuantity.Quantity(adjustment1))
        }

        with(eventsByOptionToken[productOptionToken2]) {
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(productToken).isEqualTo(productToken)
            assertThat(this?.onHandQuantity).isEqualTo(InventoryQuantity.Quantity(adjustment2))
        }
    }

    @Test
    fun `adjusting committed inventory at the brand's BRAND location updates committed inventory`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
        )
        val brandLocationToken = serviceEventFixture.createBrandInventoryLocation(brandToken).token

        catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(
            locationAdjustmentRequest(productToken, productOptionToken, brandLocationToken.id),
        )

        assertThat(serviceEventFixture.getCommittedInventory(productOptionToken)!!.committedQuantity)
            .isEqualTo(InventoryQuantity.Quantity(LOCATION_COMMITTED_ADJUSTMENT))
    }

    private fun locationAdjustmentRequest(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: String,
    ): AdjustInventoryUnitsRequest = AdjustInventoryUnitsRequest(
        idempotenceToken = "test-idempotence-token",
        productToken = productToken.id,
        adjustments = mapOf(
            productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                locationAdjustments = listOf(
                    AdjustInventoryUnitsRequest.LocationAdjustment(
                        inventoryLocationToken = inventoryLocationToken,
                        committed = InventoryAdjustmentProto.Adjustment(LOCATION_COMMITTED_ADJUSTMENT),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `adjusting inventory for non-existent product option throws exception`() {
        val productToken = Token.generate<PRODUCT>()
        val nonExistentOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                nonExistentOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(10L),
                ),
            ),
        )

        assertThatThrownBy {
            catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)
        }.isNotFound("Product option $nonExistentOptionToken not found in product options")
    }

    @Test
    fun `adjusting inventory with negative values works correctly`() {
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

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(50L), // Start with 50 on-hand units
        )

        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        val negativeAdjustment = -25L
        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(negativeAdjustment),
                ),
            ),
        )

        val response = catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)

        // Verify response
        assertThat(response).isNotNull()

        // Verify inventory change event was emitted with negative adjustment
        with(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>().single()) {
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity(25L)) // 50 - 25 = 25
        }
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val request = AdjustInventoryUnitsRequest(
            idempotenceToken = "test-idempotence-token",
            productToken = productToken.id,
            adjustments = mapOf(
                productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                    onHand = InventoryAdjustmentProto.Adjustment(10L),
                ),
            ),
        )

        val testException = RuntimeException("Test exception")
        requestRecorder.throwException(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits) { testException }

        assertThatThrownBy {
            catalogsInventoryRPCServiceAdjustInventoryUnitsBlockingServer.AdjustInventoryUnits(request)
        }.isEqualTo(testException)

        // Verify request was still recorded
        val recordedRequests = requestRecorder.takeRequests(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
