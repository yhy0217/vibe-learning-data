package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isInstanceOf
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobLocker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.time.TestClock
import com.faire.fulfillment.client.FakeBackendShipmentFulfillmentClient
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.proto.data.ShipmentState
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.ParsedFulfillmentItem
import com.faire.shipping.fulfillment.service.RealFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.SimulateFulfillmentRequestPushedRequest
import com.faire.shipping.proto.SimulateFulfillmentShipmentDeliveredRequest
import com.faire.shipping.proto.SimulateFulfillmentShipmentShippedRequest
import com.faire.shipping.proto.SimulatedFulfillmentShipmentsResponse
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val ORDERED_QUANTITY = 3L
private const val SHIPPED_QUANTITY = 2L
private const val SIMULATE_SHIPMENT_PATH = "/api/v3/shipping/admin/fulfillment/simulate-shipment"
private const val SIMULATE_PUSHED_PATH = "$SIMULATE_SHIPMENT_PATH/pushed"
private const val SIMULATE_SHIPPED_PATH = "$SIMULATE_SHIPMENT_PATH/shipped"
private const val SIMULATE_DELIVERED_PATH = "$SIMULATE_SHIPMENT_PATH/delivered"
private const val VENDOR_PRODUCT_ID = "vendor-product"
private const val VENDOR_INVENTORY_ID = "vendor-inventory"
private const val TEST_RECIPIENT_NAME = "Test Recipient"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentShipmentAdminActionTest {
    @MiskTestModule
    private val module = ShipmentSimulationTestModule()

    @Inject
    private lateinit var action: SimulateFulfillmentShipmentAdminAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var fulfillmentRequestService: FulfillmentRequestService

    @Inject
    private lateinit var backendShipmentFulfillmentClient: FakeBackendShipmentFulfillmentClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    @BeforeEach
    fun setup() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
    }

    @Test
    fun `simulates a shipment being shipped and then delivered`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)

        val shippedResponse = simulateShippedInScope(shippedRequest(fulfillmentRequestToken, productOptionToken))

        assertThat(shippedResponse.fulfillmentOrderToken).isEqualTo(fulfillmentOrderToken.id)
        val shippedRequest = shippedResponse.fulfillmentRequests.single()
        with(shippedRequest) {
            assertThat(token).isEqualTo(fulfillmentRequestToken.id)
            assertThat(pushStatus).isEqualTo(FulfillmentRequest.PushStatus.NOT_PUSHED)
        }
        val requestItem = shippedRequest.items.single()
        assertThat(requestItem.quantity).isEqualTo(ORDERED_QUANTITY)
        with(shippedResponse.fulfillmentProductVendorMatches.single()) {
            assertThat(token).isEqualTo(requestItem.fulfillmentProductVendorMatchToken)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken.id)
        }
        val shipment = shippedResponse.fulfillmentShipments.single()
        with(shipment) {
            assertThat(this.fulfillmentRequestToken).isEqualTo(fulfillmentRequestToken.id)
            assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            assertThat(externalShipmentId).startsWith("sim-")
            assertThat(trackingCode).startsWith("SIM")
            assertThat(carrier).isEqualTo("USPS")
            assertThat(fulfillmentCost).isEqualTo(moneyOf(10_00, CurrencyUnit.USD))
            assertThat(fulfillmentShipmentStatus).isEqualTo(FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP)
        }
        with(shipment.items.single()) {
            assertThat(fulfillmentShipmentToken).isEqualTo(shipment.token)
            assertThat(fulfillmentRequestItemToken).isEqualTo(requestItem.token)
            assertThat(quantity).isEqualTo(SHIPPED_QUANTITY)
        }
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken).map { it.id })
            .containsExactly(shipment.shipmentToken)

        val deliveredResponse = simulateDeliveredInScope(
            SimulateFulfillmentShipmentDeliveredRequest(
                fulfillmentRequestToken = fulfillmentRequestToken.id,
                externalShipmentId = shipment.externalShipmentId,
            ),
        )

        assertThat(deliveredResponse.fulfillmentShipments.single().fulfillmentShipmentStatus)
            .isEqualTo(FulfillmentShipmentStatus.DELIVERED)
        with(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls().single()) {
            assertThat(shipmentToken.id).isEqualTo(shipment.shipmentToken)
            assertThat(trackingStatus).isEqualTo(ShipmentState.State.DELIVERED)
        }
        val listedResponse = listShipmentsInScope(fulfillmentOrderToken)
        assertThat(listedResponse).isEqualTo(deliveredResponse)
    }

    @Test
    fun `simulates a shipment with caller-provided details`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)
        val externalShipmentId = "custom-${UUID.randomUUID()}"
        val trackingNumber = "TRACK${UUID.randomUUID()}"
        val fulfillmentCost = moneyOf(12_34, CurrencyUnit.CAD)
        val deliveredAt = clock.currentDateTime().minusHours(1)

        val shippedResponse = simulateShippedInScope(
            shippedRequest(fulfillmentRequestToken, productOptionToken).copy(
                externalShipmentId = " $externalShipmentId ",
                trackingNumber = trackingNumber,
                carrier = "FedEx",
                fulfillmentCost = fulfillmentCost,
            ),
        )

        with(shippedResponse.fulfillmentShipments.single()) {
            assertThat(this.externalShipmentId).isEqualTo(externalShipmentId)
            assertThat(trackingCode).isEqualTo(trackingNumber)
            assertThat(carrier).isEqualTo("FedEx")
            assertThat(this.fulfillmentCost).isEqualTo(fulfillmentCost)
        }

        val deliveredResponse = simulateDeliveredInScope(
            SimulateFulfillmentShipmentDeliveredRequest(
                fulfillmentRequestToken = fulfillmentRequestToken.id,
                externalShipmentId = externalShipmentId,
                deliveredAt = deliveredAt.millis,
            ),
        )

        assertThat(deliveredResponse.fulfillmentShipments.single().fulfillmentShipmentStatus)
            .isEqualTo(FulfillmentShipmentStatus.DELIVERED)
        assertThat(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls().single().eventTimestamp)
            .isEqualTo(deliveredAt.millis)
    }

    @Test
    fun `simulatePushed marks the fulfillment request pushed with a simulated ShipBob order id`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, Token.generate<PRODUCT_OPTION>())

        val response = simulatePushedInScope(fulfillmentRequestToken)

        with(response.fulfillmentRequests.single()) {
            assertThat(token).isEqualTo(fulfillmentRequestToken.id)
            assertThat(pushStatus).isEqualTo(FulfillmentRequest.PushStatus.PUSHED)
            assertThat(fulfillmentStatus).isEqualTo(FulfillmentRequest.FulfillmentStatus.PROCESSING)
            assertThat(externalOrderId).startsWith("sim-order-")
            assertThat(pushedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `simulatePushed rejects a fulfillment request that is already pushed`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, Token.generate<PRODUCT_OPTION>())
        val externalOrderId = simulatePushedInScope(fulfillmentRequestToken).fulfillmentRequests.single().externalOrderId

        assertThatThrownBy {
            simulatePushedInScope(fulfillmentRequestToken)
        }.isBadRequest("Fulfillment request ${fulfillmentRequestToken.id} cannot be pushed (pushStatus: PUSHED)")
        assertThat(listShipmentsInScope(fulfillmentOrderToken).fulfillmentRequests.single().externalOrderId)
            .isEqualTo(externalOrderId)
    }

    @Test
    fun `simulateShipped rejects an externalShipmentId that already exists`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)
        val request = shippedRequest(fulfillmentRequestToken, productOptionToken)
            .copy(externalShipmentId = "duplicate-${UUID.randomUUID()}")
        simulateShippedInScope(request)

        assertThatThrownBy {
            simulateShippedInScope(request)
        }.isBadRequest("A ShipBob shipment with externalShipmentId ${request.externalShipmentId} already exists")
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)).hasSize(1)
    }

    @Test
    fun `simulateShipped rejects items that are not on the fulfillment request`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, Token.generate<PRODUCT_OPTION>())
        val otherProductOptionToken = Token.generate<PRODUCT_OPTION>()
        createProductVendorMatch(otherProductOptionToken)

        assertThatThrownBy {
            simulateShippedInScope(shippedRequest(fulfillmentRequestToken, otherProductOptionToken))
        }.isBadRequest(
            "Items are not on fulfillment request ${fulfillmentRequestToken.id} or exceed its unshipped quantity: " +
                "${otherProductOptionToken.id} (REGULAR, quantity $SHIPPED_QUANTITY)",
        )
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)).isEmpty()
    }

    @Test
    fun `simulateShipped allows only the unshipped quantity of the request line`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)
        simulateShippedInScope(shippedRequest(fulfillmentRequestToken, productOptionToken))

        assertThatThrownBy {
            simulateShippedInScope(shippedRequest(fulfillmentRequestToken, productOptionToken))
        }.isBadRequest(
            "Items are not on fulfillment request ${fulfillmentRequestToken.id} or exceed its unshipped quantity: " +
                "${productOptionToken.id} (REGULAR, quantity $SHIPPED_QUANTITY)",
        )
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)).hasSize(1)

        val remainingQuantity = ORDERED_QUANTITY - SHIPPED_QUANTITY
        val response = simulateShippedInScope(
            shippedRequest(fulfillmentRequestToken, productOptionToken, quantity = remainingQuantity),
        )

        assertThat(response.fulfillmentShipments.flatMap { it.items }.map { it.quantity })
            .containsExactlyInAnyOrder(SHIPPED_QUANTITY, remainingQuantity)
    }

    @Test
    fun `simulateShipped is rejected while another ShipBob shipment create holds the lock`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)

        val lockResult = refreshableGlobalLock.tryAcquire(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken),
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            assertThatThrownBy {
                simulateShippedInScope(shippedRequest(fulfillmentRequestToken, productOptionToken))
            }.isConflict(
                "Another ShipBob shipment is being created for fulfillment request ${fulfillmentRequestToken.id}, " +
                    "try again shortly",
            )
        }

        assertThat(lockResult).isInstanceOf<LockAcquisitionResult.Held<*>>()
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)).isEmpty()
    }

    @Test
    fun `simulateDelivered rejects a shipment that is already delivered`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)
        val externalShipmentId = simulateShippedInScope(shippedRequest(fulfillmentRequestToken, productOptionToken))
            .fulfillmentShipments.single().externalShipmentId
        val deliveredRequest = SimulateFulfillmentShipmentDeliveredRequest(
            fulfillmentRequestToken = fulfillmentRequestToken.id,
            externalShipmentId = externalShipmentId,
        )
        simulateDeliveredInScope(deliveredRequest)

        assertThatThrownBy { simulateDeliveredInScope(deliveredRequest) }
            .isBadRequest("Shipment $externalShipmentId is already delivered")
        assertThat(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls()).hasSize(1)
    }

    @Test
    fun `listShipments is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()

        val response = endpointInvoker.get(
            path = SIMULATE_SHIPMENT_PATH,
            queries = mapOf("fulfillment_order_token" to Token.generate<FULFILLMENT_ORDER>().id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `simulatePushed is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()

        val response = endpointInvoker.post(
            path = SIMULATE_PUSHED_PATH,
            request = SimulateFulfillmentRequestPushedRequest(
                fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>().id,
            ),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `simulatePushed is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, Token.generate<PRODUCT_OPTION>())

        val response = endpointInvoker.post(
            path = SIMULATE_PUSHED_PATH,
            request = SimulateFulfillmentRequestPushedRequest(fulfillmentRequestToken = fulfillmentRequestToken.id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
        assertThat(listShipmentsInScope(fulfillmentOrderToken).fulfillmentRequests.single().pushStatus)
            .isEqualTo(FulfillmentRequest.PushStatus.NOT_PUSHED)
    }

    @Test
    fun `simulateShipped is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()

        val response = endpointInvoker.post(
            path = SIMULATE_SHIPPED_PATH,
            request = shippedRequest(Token.generate<FULFILLMENT_REQUEST>(), Token.generate<PRODUCT_OPTION>()),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `simulateShipped is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val fulfillmentRequestToken = createFulfillmentRequest(fulfillmentOrderToken, productOptionToken)

        val response = endpointInvoker.post(
            path = SIMULATE_SHIPPED_PATH,
            request = shippedRequest(fulfillmentRequestToken, productOptionToken),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
        assertThat(backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)).isEmpty()
    }

    @Test
    fun `listShipments is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()

        val response = endpointInvoker.get(
            path = SIMULATE_SHIPMENT_PATH,
            queries = mapOf("fulfillment_order_token" to Token.generate<FULFILLMENT_ORDER>().id),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
    }

    @Test
    fun `simulateDelivered is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()

        val response = endpointInvoker.post(
            path = SIMULATE_DELIVERED_PATH,
            request = SimulateFulfillmentShipmentDeliveredRequest(
                fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>().id,
                externalShipmentId = "sim-shipment",
            ),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(401)
    }

    @Test
    fun `simulateDelivered is forbidden for admins without the required capability`() {
        setAdminUserWithoutCapability()

        val response = endpointInvoker.post(
            path = SIMULATE_DELIVERED_PATH,
            request = SimulateFulfillmentShipmentDeliveredRequest(
                fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>().id,
                externalShipmentId = "sim-shipment",
            ),
            sessionHeaderValue = null,
        )

        assertThat(response.code).isEqualTo(403)
        assertThat(backendShipmentFulfillmentClient.getUpdateTrackingStatusCalls()).isEmpty()
    }

    private fun setAdminUserWithoutCapability() {
        val userToken = Token.generate<USER>()
        sessionDataProvider.setAdminUser(userToken)
        capabilitiesClient.setUserCapabilities(userToken, setOf(CapabilityEnum.DEFAULT_EMPLOYEE))
    }

    private fun createFulfillmentRequest(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Token<FULFILLMENT_REQUEST> {
        createProductVendorMatch(productOptionToken)
        return fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressSeeder.create(),
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(100_00, CurrencyUnit.USD),
            fulfillmentItems = listOf(ParsedFulfillmentItem(productOptionToken = productOptionToken, quantity = ORDERED_QUANTITY)),
            sourceOrderReferenceId = null,
            recipientName = TEST_RECIPIENT_NAME,
        )
    }

    private fun simulatePushedInScope(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): SimulatedFulfillmentShipmentsResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            action.simulatePushed(
                SimulateFulfillmentRequestPushedRequest(fulfillmentRequestToken = fulfillmentRequestToken.id),
            )
        }
    }

    private fun simulateShippedInScope(
        request: SimulateFulfillmentShipmentShippedRequest,
    ): SimulatedFulfillmentShipmentsResponse {
        return actionScopedRequestInformationProvider.enteringActionScope { action.simulateShipped(request) }
    }

    private fun simulateDeliveredInScope(
        request: SimulateFulfillmentShipmentDeliveredRequest,
    ): SimulatedFulfillmentShipmentsResponse {
        return actionScopedRequestInformationProvider.enteringActionScope { action.simulateDelivered(request) }
    }

    private fun listShipmentsInScope(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): SimulatedFulfillmentShipmentsResponse {
        return actionScopedRequestInformationProvider.enteringActionScope { action.listShipments(fulfillmentOrderToken) }
    }

    private fun shippedRequest(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        productOptionToken: Token<PRODUCT_OPTION>,
        quantity: Long = SHIPPED_QUANTITY,
    ): SimulateFulfillmentShipmentShippedRequest {
        return SimulateFulfillmentShipmentShippedRequest(
            fulfillmentRequestToken = fulfillmentRequestToken.id,
            fulfillmentRequestItems = listOf(
                FulfillmentItem(
                    productOptionToken = productOptionToken.id,
                    quantity = quantity,
                    itemType = FulfillmentRequestItemType.REGULAR,
                ),
            ),
        )
    }

    private fun createProductVendorMatch(productOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = Token.generate<PRODUCT>(),
                productOptionToken = productOptionToken,
                vendorProductId = VENDOR_PRODUCT_ID,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                syncedAt = clock.currentDateTime(),
            )
        }
    }
}

private class ShipmentSimulationTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingCrdbAppModule()).with(
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
                object : KAbstractModule() {
                    override fun configure() {
                        bind<FulfillmentShipmentEventsService>().to<RealFulfillmentShipmentEventsService>()
                    }
                },
            ),
        )
        install(FaireAuthModule())
    }
}
