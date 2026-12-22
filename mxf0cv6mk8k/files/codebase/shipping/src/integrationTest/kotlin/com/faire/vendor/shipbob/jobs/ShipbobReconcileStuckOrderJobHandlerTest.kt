package com.faire.vendor.shipbob.jobs

import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.fulfillment.staging_simulation.admin.SimulateFulfillmentShipmentAdminAction
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShippingTransaction
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.DisableInjectorCache
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipment
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXTERNAL_ORDER_ID = 364436187L
private const val RECOVERED_ORDER_ID = 364436189L
private const val SHIPMENT_ID_1 = 101
private const val SHIPMENT_ID_2 = 102

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
internal class ShipbobReconcileStuckOrderJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var handler: ShipbobReconcileStuckOrderJobHandler

    @Inject
    private lateinit var fulfillmentShipmentEventsService: FakeFulfillmentShipmentEventsService

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private val brandOrderToken = Token.generate<TokenType.BRAND_ORDER>()
    private val brandToken = Token.generate<TokenType.BRAND>()
    private val productOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()

    private lateinit var fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>

    @BeforeEach
    fun setUp() {
        fulfillmentShipmentEventsService.reset()
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        val addressToken = shippingAddressSeeder.create()
        val retailerToken = shippingRetailerSeeder.create()
        shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            token = brandOrderToken,
            brandToken = brandToken,
        )
        transactor.callPrimary { session ->
            fulfillmentRequestToken = dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = EXTERNAL_ORDER_ID.toString(),
                sourceOrderReferenceId = brandOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token

            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access-token"),
                refreshToken = null,
                accessTokenExpiresAt = clock.currentDateTime().plusDays(1),
                refreshTokenExpiresAt = null,
            )

            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = true,
            )
        }
    }

    @Test
    fun `creates all shipments of a fully shipped order`() {
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id, quantity = 3L),
                ),
            ),
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_2.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = "tester-${productOptionToken.id}"),
                ),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_2, amount = 5.5))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        val createdShipments = fulfillmentShipmentEventsService.getCreatedShipments()
        assertThat(createdShipments).hasSize(2)

        val expectedRequestToken = fulfillmentRequestToken
        val expectedProductOptionToken = productOptionToken
        val firstShipment = createdShipments.single { it.externalShipmentId == SHIPMENT_ID_1.toString() }
        with(firstShipment) {
            assertThat(fulfillmentRequestToken).isEqualTo(expectedRequestToken)
            assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            assertThat(fulfillmentPrice).isEqualTo(moneyOf(10_00, CurrencyUnit.USD))
        }
        with(firstShipment.shippedFulfillmentProductIdentifiers.single()) {
            assertThat(productOptionToken).isEqualTo(expectedProductOptionToken)
            assertThat(quantity).isEqualTo(3L)
            assertThat(itemType).isEqualTo(FulfillmentRequestItemType.REGULAR)
        }

        with(createdShipments.single { it.externalShipmentId == SHIPMENT_ID_2.toString() }) {
            assertThat(fulfillmentPrice).isEqualTo(moneyOf(5_50, CurrencyUnit.USD))
            assertThat(shippedFulfillmentProductIdentifiers.single().itemType)
                .isEqualTo(FulfillmentRequestItemType.TESTER)
        }
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.PROCESSING)
        }
    }

    @Test
    fun `includes surcharges in fulfillment price`() {
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id, quantity = 3L),
                ),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 20.0))
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(
                shipmentId = SHIPMENT_ID_1,
                amount = 3.85,
                transactionId = "fuel_$SHIPMENT_ID_1",
                transactionFee = "Outsourced Fuel Surcharge",
            ),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().single().fulfillmentPrice)
            .isEqualTo(moneyOf(23_85, CurrencyUnit.USD))
    }

    @Test
    fun `skips when the fulfillment request source is a fulfillment order token`() {
        val batchedFulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val batchedAddressToken = shippingAddressSeeder.create()
        val batchedRequestToken = transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = batchedFulfillmentOrderToken,
                shippingAddressToken = batchedAddressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = "batched-stuck-order",
                sourceOrderReferenceId = batchedFulfillmentOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(batchedRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "Fulfillment request ${batchedRequestToken.id} references a fulfillment order; " +
                "batched stuck-order reconciliation is not supported",
        )
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `skips when the ShipBob order was simulated`() {
        val simulatedExternalOrderId = "${SimulateFulfillmentShipmentAdminAction.SIMULATED_EXTERNAL_ORDER_ID_PREFIX}1"
        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenForUpdate(session, fulfillmentRequestToken)
            dbFulfillmentRequest.markOrderPushed(simulatedExternalOrderId, clock.currentDateTime())
            session.save(dbFulfillmentRequest)
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message)
            .isEqualTo("ShipBob order $simulatedExternalOrderId was simulated and does not exist in ShipBob")
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `skips when billing data is not yet posted for a shipment`() {
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id)),
            ),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `skips when the brand order is canceled`() {
        val canceledExternalOrderId = 364437000L
        val canceledBrandOrderToken = Token.generate<TokenType.BRAND_ORDER>()
        val canceledAddressToken = shippingAddressSeeder.create()
        val canceledRetailerToken = shippingRetailerSeeder.create()
        shippingBrandOrderSeeder.create(
            retailerToken = canceledRetailerToken,
            token = canceledBrandOrderToken,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
        )
        val canceledRequestToken = transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = canceledAddressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = canceledExternalOrderId.toString(),
                sourceOrderReferenceId = canceledBrandOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token
        }
        shipbobServiceApi.addOrder(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = canceledExternalOrderId,
                referenceId = canceledRequestToken.id,
                orderNumber = canceledBrandOrderToken.id,
                status = ShipbobOrderStatus.FULFILLED,
                shipments = listOf(
                    ShipbobGetOrderTestHelpers.createShipbobShipment(
                        id = SHIPMENT_ID_1.toLong(),
                        orderId = canceledExternalOrderId,
                        products = listOf(
                            ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id),
                        ),
                    ),
                ),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(canceledRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "Brand order ${canceledBrandOrderToken.id} is already CANCELED; " +
                "refusing to create additional ShipBob shipments",
        )
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `skips when all ShipBob shipments already exist`() {
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id)),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken,
                shipmentToken = Token.generate<SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = SHIPMENT_ID_1.toString(),
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
            )
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.PROCESSING)
        }
    }

    @Test
    fun `marks the fulfillment request canceled when the ShipBob order is cancelled`() {
        registerOrder(status = ShipbobOrderStatus.CANCELLED)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.pushStatus).isEqualTo(PushStatus.CANCELED)
        }
    }

    @Test
    fun `marks the fulfillment request as a vendor exception when ShipBob reports the order in exception`() {
        registerOrder(status = ShipbobOrderStatus.EXCEPTION)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.VENDOR_EXCEPTION)
        }
    }

    @Test
    fun `resumes processing when ShipBob reports the order processing again after an exception`() {
        markFulfillmentRequestVendorException()
        registerOrder(status = ShipbobOrderStatus.PROCESSING)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.PROCESSING)
        }
    }

    @Test
    fun `creates shipments and resumes processing when ShipBob fulfills an order that was in exception`() {
        markFulfillmentRequestVendorException()
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id)),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().single().externalShipmentId)
            .isEqualTo(SHIPMENT_ID_1.toString())
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.PROCESSING)
        }
    }

    @Test
    fun `keeps the fulfillment request in vendor exception while ShipBob reports import review`() {
        markFulfillmentRequestVendorException()
        registerOrder(status = ShipbobOrderStatus.IMPORT_REVIEW)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.VENDOR_EXCEPTION)
        }
    }

    @Test
    fun `keeps the fulfillment request in vendor exception when ShipBob omits the order status`() {
        markFulfillmentRequestVendorException()
        registerOrder(status = null)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.fulfillmentStatus).isEqualTo(FulfillmentStatus.VENDOR_EXCEPTION)
        }
    }

    @Test
    fun `marks the fulfillment request canceled when ShipBob does not find an order pushed past the minimum age`() {
        markFulfillmentRequestPushed(clock.currentDateTime().minusDays(10))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("ShipBob order $EXTERNAL_ORDER_ID does not exist in ShipBob")
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.pushStatus).isEqualTo(PushStatus.CANCELED)
        }
    }

    @Test
    fun `creates the shipments of the order matching the reference id when ShipBob no longer finds the stored order`() {
        markFulfillmentRequestPushed(clock.currentDateTime().minusDays(10))
        registerOrder(recoveredOrderShipment(RECOVERED_ORDER_ID), id = RECOVERED_ORDER_ID)
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId })
            .containsExactly(SHIPMENT_ID_1.toString())
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.pushStatus).isEqualTo(PushStatus.PUSHED)
            assertThat(request.externalOrderId).isEqualTo(RECOVERED_ORDER_ID.toString())
        }
    }

    @Test
    fun `leaves the fulfillment request pushed when ShipBob has multiple live orders for a request whose order is missing`() {
        markFulfillmentRequestPushed(clock.currentDateTime().minusDays(10))
        registerOrder(recoveredOrderShipment(RECOVERED_ORDER_ID), id = RECOVERED_ORDER_ID)
        registerOrder(recoveredOrderShipment(RECOVERED_ORDER_ID + 1), id = RECOVERED_ORDER_ID + 1)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(
            "ShipBob has no order $EXTERNAL_ORDER_ID but multiple live orders for ${fulfillmentRequestToken.id}: " +
                "$RECOVERED_ORDER_ID,${RECOVERED_ORDER_ID + 1}; not canceling",
        )
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.pushStatus).isEqualTo(PushStatus.PUSHED)
            assertThat(request.externalOrderId).isEqualTo(EXTERNAL_ORDER_ID.toString())
        }
    }

    @Test
    fun `leaves the fulfillment request pushed when ShipBob does not find an order pushed within the minimum age`() {
        markFulfillmentRequestPushed(clock.currentDateTime().minusHours(1))

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("ShipBob order $EXTERNAL_ORDER_ID does not exist in ShipBob yet")
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
        transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            assertThat(request.pushStatus).isEqualTo(PushStatus.PUSHED)
        }
    }

    @Test
    fun `skips when shipment tracking sync is not enabled for the brand`() {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = false,
            )
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `skips when the fulfillment request is no longer processing`() {
        val shippedAddressToken = shippingAddressSeeder.create()
        val shippedRequestToken = transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = shippedAddressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = "99999",
                sourceOrderReferenceId = brandOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.SHIPPED,
            ).token
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(ShipbobReconcileStuckOrderJob(shippedRequestToken))
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    fun `retries when shipment create lock is held`() {
        registerOrder(
            ShipbobGetOrderTestHelpers.createShipbobShipment(
                id = SHIPMENT_ID_1.toLong(),
                orderId = EXTERNAL_ORDER_ID,
                products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id)),
            ),
        )
        shipbobServiceApi.addTransaction(createShipbobShippingTransaction(shipmentId = SHIPMENT_ID_1, amount = 10.0))

        lateinit var result: JobRun
        refreshableGlobalLock.tryAcquire(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken),
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            result = actionScopedRequestInformationProvider.enteringActionScope {
                handler.handle(ShipbobReconcileStuckOrderJob(fulfillmentRequestToken))
            }
        }

        assertThat(result.state).isEqualTo(RunState.NOT_READY)
        assertThat(result.retry).isTrue()
        assertThat(result.message).contains("ShipBob shipment create lock held for ${fulfillmentRequestToken.id}")
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    private fun markFulfillmentRequestVendorException() {
        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenForUpdate(session, fulfillmentRequestToken)
            dbFulfillmentRequest.markVendorExceptionIfProcessing()
            session.save(dbFulfillmentRequest)
        }
    }

    private fun markFulfillmentRequestPushed(pushedAt: DateTime) {
        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenForUpdate(session, fulfillmentRequestToken)
            dbFulfillmentRequest.markOrderPushed(EXTERNAL_ORDER_ID.toString(), pushedAt)
            session.save(dbFulfillmentRequest)
        }
    }

    private fun recoveredOrderShipment(orderId: Long): ShipbobShipment {
        return ShipbobGetOrderTestHelpers.createShipbobShipment(
            id = SHIPMENT_ID_1.toLong(),
            orderId = orderId,
            products = listOf(ShipbobGetOrderTestHelpers.createShipbobOrderShipmentProduct(referenceId = productOptionToken.id)),
        )
    }

    private fun registerOrder(
        vararg shipments: ShipbobShipment,
        status: ShipbobOrderStatus? = ShipbobOrderStatus.FULFILLED,
        id: Long = EXTERNAL_ORDER_ID,
    ) {
        shipbobServiceApi.addOrder(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = id,
                referenceId = fulfillmentRequestToken.id,
                orderNumber = brandOrderToken.id,
                status = status,
                shipments = shipments.toList(),
            ),
        )
    }
}
