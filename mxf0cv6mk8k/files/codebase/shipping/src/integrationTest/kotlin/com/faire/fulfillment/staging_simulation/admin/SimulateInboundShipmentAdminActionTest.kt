package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.USER
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.proto.SimulateInboundShipmentRequest
import com.faire.shipping.proto.SimulatedInboundItemQuantity
import com.faire.shipping.proto.SimulatedInboundShipmentStatus
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test

private const val PATH = "/api/v3/shipping/admin/fulfillment/simulate-inbound-shipment"
private const val WRO_ID = "100234"
private const val CANCELLED_WRO_ID = "100235"
private const val INVENTORY_ID = "2345"
private val EXPECTED_ARRIVAL_DATE = LocalDate(2026, 1, 15)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class SimulateInboundShipmentAdminActionTest {
    @MiskTestModule
    private val module = InboundSimulationTestModule()

    @Inject
    private lateinit var action: SimulateInboundShipmentAdminAction

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shipments: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var containers: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var items: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var stored: FulfillmentInboundShipmentTestHelper

    private val brand = Token.generate<BRAND>()

    @Test
    fun `moves only the selected inbound between ShipBob statuses without recording a vendor sync`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID, expectedArrivalDate = EXPECTED_ARRIVAL_DATE)
        val other = shipments.seedDraft(brand)
        shipments.seed(brandToken = Token.generate())

        with(actionScopedRequestInformationProvider.enteringActionScope { action.list(brand) }) {
            assertThat(inboundShipments.map { it.inboundShipmentToken }).containsExactlyInAnyOrder(token.id, other.id)
            assertThat(inboundShipments.single { it.inboundShipmentToken == other.id }.canSimulate).isFalse()
            assertThat(availableVendorStatuses).contains("ProcessingAtHub", "Arrived")
        }
        val processing = simulate(token, "ProcessingAtHub")
        assertThat(processing.status).isEqualTo(Status.RECEIVING)
        assertThat(processing.expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE.toString())
        val filtered = actionScopedRequestInformationProvider.enteringActionScope { action.list(brand, query = WRO_ID) }
        assertThat(filtered.inboundShipments.single()).isEqualTo(processing)

        simulate(token, "Arrived")
        stored.assertStoredHeader(token) {
            assertThat(status).isEqualTo(Status.ARRIVED)
            assertThat(vendorStatus).isEqualTo("Arrived")
            assertThat(vendorId).isEqualTo(WRO_ID)
            assertThat(vendorLastUpdatedAt).isNull()
            assertThat(lastSyncedAt).isNull()
        }
        stored.assertStoredHeader(other) { assertThat(status).isEqualTo(Status.DRAFT) }
    }

    @Test
    fun `completed can receive and stow all expected units for active items only`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val container = containers.seed(token)
        items.seed(container, vendorInventoryId = INVENTORY_ID, expectedQuantity = 12, stowedQuantity = 0)
        items.seed(container, vendorInventoryId = "2346", expectedQuantity = 5, receivedQuantity = 3, stowedQuantity = 2)
        items.seed(container, vendorInventoryId = "2347", expectedQuantity = 7, deletedAt = clock.currentDateTime())

        val listed = actionScopedRequestInformationProvider.enteringActionScope { action.items(brand, token) }
        val quantities = listed.items.map { item ->
            SimulatedInboundItemQuantity(
                inboundShipmentItemToken = item.inboundShipmentItemToken,
                quantity = item.expectedQuantity,
            )
        }
        val result = simulate(token, "Completed", itemQuantities = quantities)

        assertThat(result.status).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
        stored.assertStoredHeader(token) { assertThat(status).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES) }
        stored.assertStoredItems(token) {
            assertThat(map { Triple(it.expectedQuantity, it.receivedQuantity, it.stowedQuantity) })
                .containsExactlyInAnyOrder(Triple(12, 12, 12), Triple(5, 5, 5), Triple(7, null, null))
        }
    }

    @Test
    fun `completed preserves stored SKU counts when quantities are omitted`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        items.seed(containers.seed(token), vendorInventoryId = INVENTORY_ID, expectedQuantity = 5, stowedQuantity = 4)

        val result = simulate(token, "Completed")

        assertThat(result.status).isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES)
        stored.assertStoredHeader(token) { assertThat(status).isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES) }
        stored.assertStoredItems(token) {
            with(single()) {
                assertThat(expectedQuantity).isEqualTo(5)
                assertThat(stowedQuantity).isEqualTo(4)
                assertThat(receivedQuantity).isNull()
            }
        }
    }

    @Test
    fun `completed sets explicit quantities including zero and leaves omitted items unchanged`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val container = containers.seed(token)
        val first = items.seed(container, vendorInventoryId = INVENTORY_ID, expectedQuantity = 12)
        val second = items.seed(container, vendorInventoryId = "2346", expectedQuantity = 4, stowedQuantity = 4)
        items.seed(container, vendorInventoryId = "2347", expectedQuantity = 3, stowedQuantity = 2)

        val result = simulate(
            token,
            "Completed",
            itemQuantities = listOf(
                SimulatedInboundItemQuantity(inboundShipmentItemToken = first.id, quantity = 10),
                SimulatedInboundItemQuantity(inboundShipmentItemToken = second.id, quantity = 0),
            ),
        )

        assertThat(result.status).isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES)
        stored.assertStoredItems(token) {
            assertThat(map { Triple(it.expectedQuantity, it.receivedQuantity, it.stowedQuantity) })
                .containsExactlyInAnyOrder(Triple(12, 10, 10), Triple(4, 0, 0), Triple(3, null, 2))
        }
    }

    @Test
    fun `rejects invalid item quantities without changing stored counts`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val container = containers.seed(token)
        val item = items.seed(container, vendorInventoryId = INVENTORY_ID, expectedQuantity = 12)
        val deleted = items.seed(container, vendorInventoryId = "2346", expectedQuantity = 5, deletedAt = clock.currentDateTime())
        val entry = SimulatedInboundItemQuantity(inboundShipmentItemToken = item.id, quantity = 10)

        assertThatThrownBy { simulate(token, "Completed", itemQuantities = listOf(entry, entry)) }
            .isBadRequest("Duplicate inbound shipment item")
        assertThatThrownBy { simulate(token, "Completed", itemQuantities = listOf(entry.copy(quantity = -1))) }
            .isBadRequest("Quantity must be non-negative")
        assertThatThrownBy { simulate(token, "Arrived", itemQuantities = listOf(entry)) }
            .isBadRequest("Setting quantities requires the Completed status")
        assertThatThrownBy {
            simulate(token, "Completed", itemQuantities = listOf(entry, entry.copy(inboundShipmentItemToken = deleted.id)))
        }.isBadRequest("All items must belong to the selected shipment and be active")
        stored.assertStoredItems(token) {
            assertThat(this).allSatisfy { storedItem ->
                assertThat(storedItem.receivedQuantity).isNull()
                assertThat(storedItem.stowedQuantity).isNull()
            }
        }
    }

    @Test
    fun `rejects overflow including omitted stowed units for the same SKU in another container`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val item = items.seed(containers.seed(token), vendorInventoryId = INVENTORY_ID)
        val other = containers.seed(token, containerNumber = 2)
        items.seed(other, vendorInventoryId = INVENTORY_ID, stowedQuantity = 1)
        val entry = SimulatedInboundItemQuantity(inboundShipmentItemToken = item.id, quantity = Int.MAX_VALUE)

        assertThatThrownBy { simulate(token, "Completed", itemQuantities = listOf(entry)) }
            .isBadRequest("Shipment quantities must not exceed 2147483647 units")
        stored.assertStoredItems(token) {
            assertThat(map { it.stowedQuantity }).containsExactlyInAnyOrder(null, 1)
        }
    }

    @Test
    fun `rejects unknown statuses and hides deleted and other brands' shipments`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val deleted = shipments.seed(brandToken = brand, deletedAt = clock.currentDateTime())
        assertThatThrownBy { simulate(token, "NotAStatus") }
            .isBadRequest("A supported ShipBob receiving status is required")
        assertThatThrownBy { simulate(token, "Arrived", Token.generate()) }.isNotFound("Inbound shipment not found")
        assertThatThrownBy { simulate(deleted, "Arrived") }.isNotFound("Inbound shipment not found")
    }

    @Test
    fun `submission in progress and missing receiving order each block simulation`() {
        val pending = shipments.seed(brandToken = brand, status = Status.SUBMITTED, externalId = WRO_ID)
        val unlinked = shipments.seed(brandToken = brand, status = Status.AWAITING)

        assertThatThrownBy { simulate(pending, "Arrived") }.isConflict("Inbound shipment submission is still in progress")
        assertThatThrownBy { simulate(unlinked, "Arrived") }.isConflict("The shipment must have a ShipBob receiving order")
    }

    @Test
    fun `does not simulate cancellation or reopen a cancelled receiving order`() {
        val open = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val cancelled = shipments.seed(
            brandToken = brand,
            status = Status.CANCELLED,
            externalId = CANCELLED_WRO_ID,
            cancelledAt = clock.currentDateTime(),
        )

        with(actionScopedRequestInformationProvider.enteringActionScope { action.list(brand) }) {
            assertThat(availableVendorStatuses).doesNotContain("Cancelled")
            assertThat(inboundShipments.single { it.inboundShipmentToken == cancelled.id }.canSimulate).isFalse()
        }
        assertThatThrownBy { simulate(open, "Cancelled") }.isBadRequest("ShipBob cancellations cannot be simulated")
        assertThatThrownBy { simulate(cancelled, "Awaiting") }.isConflict("Cancelled inbound shipments cannot be changed")
    }

    @Test
    fun `no simulator endpoint runs in production`() {
        env.of(Env.PRODUCTION) {
            assertThatThrownBy { action.list(brand) }.isForbidden("This endpoint is not available in production")
            assertThatThrownBy { action.items(brand, Token.generate()) }.isForbidden("This endpoint is not available in production")
            assertThatThrownBy { simulate(Token.generate(), "Processing") }
                .isForbidden("This endpoint is not available in production")
        }
    }

    @Test
    fun `read access does not grant permission to change statuses`() {
        val token = shipments.seed(brandToken = brand, externalId = WRO_ID)
        val request = SimulateInboundShipmentRequest(
            brandToken = brand.id,
            inboundShipmentToken = token.id,
            vendorStatus = "Arrived",
        )
        val user = Token.generate<USER>()
        sessionDataProvider.setAdminUser(user)
        capabilitiesClient.setUserCapabilities(user, setOf(CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS))
        assertReadStatus(200)
        assertPostStatus(request, 403)
        capabilitiesClient.setUserCapabilities(user, setOf(CapabilityEnum.ADMIN_MANAGE_PRODUCT_INVENTORY))
        assertReadStatus(403)
        assertPostStatus(request.copy(vendorStatus = null), 400)
        assertPostStatus(request, 200)
    }

    private fun assertReadStatus(expected: Int) {
        endpointInvoker.get(
            path = "$PATH/list",
            queries = mapOf("brand_token" to brand.id),
            sessionHeaderValue = null,
        ).use { assertThat(it.code).isEqualTo(expected) }
    }

    private fun assertPostStatus(request: SimulateInboundShipmentRequest, expected: Int) {
        endpointInvoker.post(path = PATH, request = request, sessionHeaderValue = null).use {
            assertThat(it.code).isEqualTo(expected)
        }
    }

    private fun simulate(
        token: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        status: String,
        brandToken: Token<BRAND> = brand,
        itemQuantities: List<SimulatedInboundItemQuantity> = listOf(),
    ): SimulatedInboundShipmentStatus {
        val request = SimulateInboundShipmentRequest(
            brandToken = brandToken.id,
            inboundShipmentToken = token.id,
            vendorStatus = status,
            itemQuantities = itemQuantities,
        )
        return actionScopedRequestInformationProvider.enteringActionScope { action.simulate(request) }
    }
}

private class InboundSimulationTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingCrdbAppModule()).with(
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
            ),
        )
        install(FaireAuthModule())
    }
}
