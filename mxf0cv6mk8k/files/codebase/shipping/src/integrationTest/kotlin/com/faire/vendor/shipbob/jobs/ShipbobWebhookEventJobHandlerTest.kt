package com.faire.vendor.shipbob.jobs

import com.faire.api.ApiException
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentSurcharge
import com.faire.shipping.fulfillment.jobs.ShipbobShippedEvent
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadInventoryItem
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadProduct
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadTracking
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShipmentPayload
import com.faire.shipping.fulfillment.service.shipbob.createShipbobShippingTransaction
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.RunJobs
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXTERNAL_SHIPMENT_ID = 55555
private const val EXTERNAL_ORDER_ID = 77777
private const val FIRST_PARCEL_SHIPMENT_ID = 1
private const val SECOND_PARCEL_SHIPMENT_ID = 2

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobWebhookEventJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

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
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private val brandOrderToken: Token<TokenType.BRAND_ORDER> = Token.generate<TokenType.BRAND_ORDER>()
    private val brandOrderToken2: Token<TokenType.BRAND_ORDER> = Token.generate<TokenType.BRAND_ORDER>()
    private val brandToken: Token<TokenType.BRAND> = Token.generate<TokenType.BRAND>()
    private val brandToken2: Token<TokenType.BRAND> = Token.generate<TokenType.BRAND>()

    private lateinit var fulfillmentRequestToken1: Token<FULFILLMENT_REQUEST>
    private lateinit var fulfillmentRequestToken2: Token<FULFILLMENT_REQUEST>

    @BeforeEach
    fun setUp() {
        jobResultsTracker.trackResultsFor<ShipbobOrderShippedEventJob>()
        jobResultsTracker.trackResultsFor<ShipbobShipmentEventJob>()

        val addressToken = shippingAddressSeeder.create()
        val retailerToken = shippingRetailerSeeder.create()
        shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            token = brandOrderToken,
            brandToken = brandToken,
        )
        shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            token = brandOrderToken2,
            brandToken = brandToken2,
        )
        transactor.callPrimary { session ->
            fulfillmentRequestToken1 = dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = brandOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token

            fulfillmentRequestToken2 = dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = brandOrderToken2.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token

            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = true,
            )

            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken2,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = true,
            )
        }
    }

    @Test
    @RunJobs
    fun `job handler successfully processes order shipped event`() {
        val shipmentId = 1
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 15949208,
        )
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 10.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(fulfillmentRequestToken).isEqualTo(fulfillmentRequestToken1)
            assertThat(externalShipmentId).isEqualTo(shipmentId.toString())
        }
        assertThat(fulfillmentShipmentEventsService.getBackendShipmentsCalls()).isEmpty()
    }

    @Test
    @RunJobs
    fun `job handler creates every parcel's backend shipments in one call before linking each parcel`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val batchedFulfillmentRequestToken = createBatchedFulfillmentRequest(fulfillmentOrderToken)

        publishOrderShippedWithTwoParcels(
            orderNumber = fulfillmentOrderToken.id,
            fulfillmentRequestToken = batchedFulfillmentRequestToken,
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        assertThat(fulfillmentShipmentEventsService.getBackendShipmentsCalls()).containsExactly(
            FakeFulfillmentShipmentEventsService.BackendShipmentsCall(
                fulfillmentOrderToken = fulfillmentOrderToken,
                fulfillmentRequestToken = batchedFulfillmentRequestToken,
                externalShipmentIds = listOf(FIRST_PARCEL_SHIPMENT_ID.toString(), SECOND_PARCEL_SHIPMENT_ID.toString()),
            ),
        )
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId })
            .containsExactly(FIRST_PARCEL_SHIPMENT_ID.toString(), SECOND_PARCEL_SHIPMENT_ID.toString())
    }

    @Test
    @RunJobs
    fun `job handler links each parcel when the backend refuses to create the parcels in one call`() {
        fulfillmentShipmentEventsService.throwExceptionOnBackendShipments(
            ApiException.externalException(statusCode = 400, message = "Duplicate tracking numbers in FBF shipments request"),
        )

        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val batchedFulfillmentRequestToken = createBatchedFulfillmentRequest(fulfillmentOrderToken)

        publishOrderShippedWithTwoParcels(
            orderNumber = fulfillmentOrderToken.id,
            fulfillmentRequestToken = batchedFulfillmentRequestToken,
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        assertThat(fulfillmentShipmentEventsService.getBackendShipmentsCalls()).isEmpty()
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId })
            .containsExactly(FIRST_PARCEL_SHIPMENT_ID.toString(), SECOND_PARCEL_SHIPMENT_ID.toString())
    }

    @Test
    @RunJobs
    fun `job handler creates each parcel's backend shipments on its own when the request is for a single brand order`() {
        publishOrderShippedWithTwoParcels(
            orderNumber = brandOrderToken.id,
            fulfillmentRequestToken = fulfillmentRequestToken1,
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        assertThat(fulfillmentShipmentEventsService.getBackendShipmentsCalls()).isEmpty()
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().map { it.externalShipmentId })
            .containsExactly(FIRST_PARCEL_SHIPMENT_ID.toString(), SECOND_PARCEL_SHIPMENT_ID.toString())
    }

    private fun createBatchedFulfillmentRequest(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): Token<FULFILLMENT_REQUEST> {
        val addressToken = shippingAddressSeeder.create()
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                sourceOrderReferenceId = fulfillmentOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
            ).token
        }
    }

    private fun publishOrderShippedWithTwoParcels(
        orderNumber: String,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ) {
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = orderNumber,
            referenceId = fulfillmentRequestToken.id,
            shipments = listOf(
                createShipbobOrderShippedPayloadShipment(
                    id = FIRST_PARCEL_SHIPMENT_ID,
                    orderId = 15949208,
                    tracking = createShipbobOrderShippedPayloadTracking(trackingNumber = "9400100000000000000001"),
                ),
                createShipbobOrderShippedPayloadShipment(
                    id = SECOND_PARCEL_SHIPMENT_ID,
                    orderId = 15949208,
                    tracking = createShipbobOrderShippedPayloadTracking(trackingNumber = "9400100000000000000002"),
                ),
            ),
        )
        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
                shipmentCosts = listOf(FIRST_PARCEL_SHIPMENT_ID, SECOND_PARCEL_SHIPMENT_ID).associateWith {
                    ShipbobShipmentCost(amount = 10.0, currencyCode = "USD", surcharges = listOf())
                },
            ),
        )
    }

    @Test
    @RunJobs
    fun `job handler creates shipments for batched fulfillment request without brand order gates`() {
        val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
        val batchedFulfillmentRequestToken = createBatchedFulfillmentRequest(fulfillmentOrderToken)
        val shipmentId = 1
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = fulfillmentOrderToken.id,
            referenceId = batchedFulfillmentRequestToken.id,
            shipments = listOf(createShipbobOrderShippedPayloadShipment(id = shipmentId, orderId = 15949208)),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
                shipmentCosts = mapOf(
                    shipmentId to ShipbobShipmentCost(
                        amount = 10.0,
                        currencyCode = "USD",
                        surcharges = listOf(
                            ShipbobShipmentSurcharge(amount = 0.8, currencyCode = "USD"),
                            ShipbobShipmentSurcharge(amount = 3.05, currencyCode = "USD"),
                        ),
                    ),
                ),
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(fulfillmentRequestToken).isEqualTo(batchedFulfillmentRequestToken)
            assertThat(externalShipmentId).isEqualTo(shipmentId.toString())
            assertThat(fulfillmentPrice).isEqualTo(moneyOf(13_85, CurrencyUnit.USD))
        }
    }

    @Test
    @RunJobs
    fun `job handler successfully processes order shipment delivered event`() {
        val deliveredShipmentToken = Token.generate<FULFILLMENT_SHIPMENT>()
        registerFulfillmentShipment(deliveredShipmentToken)
        val expectedDeliveredAt = clock.currentDateTime()
        val payload = createShipbobShipmentPayload(
            id = EXTERNAL_SHIPMENT_ID,
            orderId = EXTERNAL_ORDER_ID,
            referenceId = fulfillmentRequestToken1.id,
            status = "Delivered",
            deliveryDate = expectedDeliveredAt.toString(),
        )

        jobPublisher.publish(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_DELIVERED,
                payload = payload,
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobShipmentEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getDeliveredUpdatesByToken().single()) {
            assertThat(fulfillmentShipmentToken).isEqualTo(deliveredShipmentToken)
            assertThat(deliveredAt).isEqualTo(expectedDeliveredAt)
        }
    }

    @Test
    @RunJobs
    fun `job handler processes multiple jobs of same type`() {
        val shipmentId1 = 1
        val shipmentId2 = 2
        val shipment1 = createShipbobOrderShippedPayloadShipment(
            id = shipmentId1,
            orderId = 12345,
            tracking = createShipbobOrderShippedPayloadTracking(
                carrier = "USPS",
                trackingNumber = "9400100000000000000001",
            ),
        )
        val shipment2 = createShipbobOrderShippedPayloadShipment(
            id = shipmentId2,
            orderId = 67890,
            tracking = createShipbobOrderShippedPayloadTracking(
                carrier = "UPS",
                trackingNumber = "1Z99999999999999999",
            ),
        )
        val payload1 = createShipbobOrderShippedPayload(
            id = 12345,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment1),
        )
        val payload2 = createShipbobOrderShippedPayload(
            id = 67890,
            orderNumber = brandOrderToken2.id,
            referenceId = fulfillmentRequestToken2.id,
            shipments = listOf(shipment2),
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId1, amount = 10.0),
        )
        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId2, amount = 15.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(payload1)),
        )
        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(payload2)),
        )

        with(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>()) {
            assertThat(this).hasSize(2)
            assertThat(this[0].succeeded).isTrue()
            assertThat(this[1].succeeded).isTrue()
        }

        with(fulfillmentShipmentEventsService.getCreatedShipments()) {
            assertThat(this).hasSize(2)
        }
    }

    @Test
    @RunJobs
    fun `job handler processes different event types`() {
        val shipmentId = 1
        val orderId = 12345
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = orderId,
            tracking = createShipbobOrderShippedPayloadTracking(
                carrier = "FedEx",
                trackingNumber = "999999999999",
            ),
        )
        val shippedPayload = createShipbobOrderShippedPayload(
            id = orderId,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )
        val deliveredExpectedToken = Token.generate<FULFILLMENT_SHIPMENT>()
        registerFulfillmentShipment(deliveredExpectedToken)
        val deliveredPayload = createShipbobShipmentPayload(
            id = EXTERNAL_SHIPMENT_ID,
            orderId = EXTERNAL_ORDER_ID,
            referenceId = fulfillmentRequestToken1.id,
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 12.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(shippedPayload)),
        )
        jobPublisher.publish(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_DELIVERED,
                payload = deliveredPayload,
            ),
        )

        with(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single()) {
            assertThat(succeeded).isTrue()
        }
        with(jobResultsTracker.getJobRunResults<ShipbobShipmentEventJob>().single()) {
            assertThat(succeeded).isTrue()
        }

        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).hasSize(1)
        assertThat(fulfillmentShipmentEventsService.getDeliveredUpdatesByToken()).hasSize(1)
        val fulfillmentShipmentToken = fulfillmentShipmentEventsService
            .getDeliveredUpdatesByToken()
            .single().fulfillmentShipmentToken
        assertThat(fulfillmentShipmentToken).isEqualTo(deliveredExpectedToken)
    }

    @Test
    @RunJobs
    fun `job handler includes tester products with TESTER item type and strips prefix`() {
        val shipmentId = 1
        val regularProductOption = Token.generate<TokenType.PRODUCT_OPTION>()
        val testerProductOption = "tester-${regularProductOption.id}"
        val realProduct = createShipbobOrderShippedPayloadProduct(
            referenceId = regularProductOption.id,
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 3)),
        )
        val testerProduct = createShipbobOrderShippedPayloadProduct(
            id = 2,
            name = "Tester Product",
            referenceId = testerProductOption,
            sku = testerProductOption,
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 1)),
        )
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 99999,
            products = listOf(realProduct, testerProduct),
        )
        val payload = createShipbobOrderShippedPayload(
            id = 99999,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 10.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(payload)),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(shippedFulfillmentProductIdentifiers).hasSize(2)

            val regular = shippedFulfillmentProductIdentifiers.single { it.itemType == FulfillmentRequestItemType.REGULAR }
            assertThat(regular.productOptionToken?.id).isEqualTo(regularProductOption.id)
            assertThat(regular.quantity).isEqualTo(3L)

            val tester = shippedFulfillmentProductIdentifiers.single { it.itemType == FulfillmentRequestItemType.TESTER }
            assertThat(tester.productOptionToken?.id).isEqualTo(regularProductOption.id)
            assertThat(tester.quantity).isEqualTo(1L)
        }
    }

    @Test
    @RunJobs
    fun `job handler processes tester-only shipment successfully`() {
        val shipmentId = 1
        val regularProductOption = Token.generate<TokenType.PRODUCT_OPTION>()
        val regularProductOption2 = Token.generate<TokenType.PRODUCT_OPTION>()
        val testerProduct1 = createShipbobOrderShippedPayloadProduct(
            referenceId = "tester-${regularProductOption.id}",
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 1)),
        )
        val testerProduct2 = createShipbobOrderShippedPayloadProduct(
            id = 2,
            referenceId = "tester-${regularProductOption2.id}",
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 1)),
        )
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 99999,
            products = listOf(testerProduct1, testerProduct2),
        )
        val payload = createShipbobOrderShippedPayload(
            id = 99999,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 5.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(payload)),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(shippedFulfillmentProductIdentifiers).hasSize(2)
            assertThat(shippedFulfillmentProductIdentifiers).allMatch { it.itemType == FulfillmentRequestItemType.TESTER }
            assertThat(shippedFulfillmentProductIdentifiers.map { it.productOptionToken?.id })
                .containsExactlyInAnyOrder(regularProductOption.id, regularProductOption2.id)
        }
    }

    @Test
    @RunJobs
    fun `job handler skips products with null referenceId`() {
        val shipmentId = 1
        val realProduct = createShipbobOrderShippedPayloadProduct(
            referenceId = "po_real456",
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 2)),
        )
        val nullRefProduct = createShipbobOrderShippedPayloadProduct(
            id = 2,
            name = "No Reference Product",
            referenceId = null,
            sku = "tester-po_real123",
            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 1)),
        )
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 88888,
            products = listOf(realProduct, nullRefProduct),
        )
        val payload = createShipbobOrderShippedPayload(
            id = 88888,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 10.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(event = ShipbobShippedEvent(payload)),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(shippedFulfillmentProductIdentifiers.single().productOptionToken?.id)
                .isEqualTo("po_real456")
        }
    }

    @Test
    @RunJobs
    fun `job handler successfully processes order shipment canceled event`() {
        val canceledShipmentToken = Token.generate<FULFILLMENT_SHIPMENT>()
        registerFulfillmentShipment(canceledShipmentToken)

        val payload = createShipbobShipmentPayload(
            id = EXTERNAL_SHIPMENT_ID,
            orderId = EXTERNAL_ORDER_ID,
            referenceId = fulfillmentRequestToken1.id,
            status = "Cancelled",
        )

        jobPublisher.publish(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_CANCELED,
                payload = payload,
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobShipmentEventJob>().single().succeeded).isTrue()
        val fulfillmentShipmentToken = fulfillmentShipmentEventsService
            .getCancelUpdatesByToken()
            .single().fulfillmentShipmentToken
        assertThat(fulfillmentShipmentToken).isEqualTo(canceledShipmentToken)
    }

    @Test
    @RunJobs
    fun `job handler successfully processes order shipment exception event`() {
        val payload = createShipbobShipmentPayload(
            id = EXTERNAL_SHIPMENT_ID,
            orderId = EXTERNAL_ORDER_ID,
            referenceId = fulfillmentRequestToken1.id,
            status = "Exception",
        )

        jobPublisher.publish(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_EXCEPTION,
                payload = payload,
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobShipmentEventJob>().single().succeeded).isTrue()
    }

    @Test
    @RunJobs
    fun `job handler successfully processes order shipment on hold event`() {
        val onHoldShipmentToken = Token.generate<FULFILLMENT_SHIPMENT>()
        registerFulfillmentShipment(onHoldShipmentToken)

        val payload = createShipbobShipmentPayload(
            id = EXTERNAL_SHIPMENT_ID,
            orderId = EXTERNAL_ORDER_ID,
            referenceId = fulfillmentRequestToken1.id,
            status = "On Hold",
        )

        jobPublisher.publish(
            ShipbobShipmentEventJob(
                topic = ShipbobWebhookTopic.SHIPMENT_ON_HOLD,
                payload = payload,
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobShipmentEventJob>().single().succeeded).isTrue()
        val fulfillmentShipmentToken = fulfillmentShipmentEventsService
            .getOnHoldUpdatesByToken()
            .single().fulfillmentShipmentToken
        assertThat(fulfillmentShipmentToken).isEqualTo(onHoldShipmentToken)
    }

    @Test
    @RunJobs
    fun `job handler uses pre-fetched shipment costs from job payload`() {
        val shipmentId = 1
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 15949208,
        )
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
                shipmentCosts = mapOf(
                    shipmentId to ShipbobShipmentCost(amount = 15.50, currencyCode = "USD", surcharges = listOf()),
                ),
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        with(fulfillmentShipmentEventsService.getCreatedShipments().single()) {
            assertThat(fulfillmentRequestToken).isEqualTo(fulfillmentRequestToken1)
            assertThat(externalShipmentId).isEqualTo(shipmentId.toString())
            assertThat(fulfillmentPrice).isEqualTo(moneyOf(15_50, CurrencyUnit.USD))
        }
    }

    @Test
    @RunJobs
    fun `job handler includes surcharges in fulfillment price`() {
        val shipmentId = 1
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(createShipbobOrderShippedPayloadShipment(id = shipmentId, orderId = 15949208)),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
                shipmentCosts = mapOf(
                    shipmentId to ShipbobShipmentCost(
                        amount = 20.0,
                        currencyCode = "USD",
                        surcharges = listOf(
                            ShipbobShipmentSurcharge(amount = 0.8, currencyCode = "USD"),
                            ShipbobShipmentSurcharge(amount = 3.05, currencyCode = "USD"),
                        ),
                    ),
                ),
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments().single().fulfillmentPrice)
            .isEqualTo(moneyOf(23_85, CurrencyUnit.USD))
    }

    @Test
    @RunJobs
    fun `job handler skips event if shipment tracking is not enabled`() {
        val shipmentId = 1
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 15949208,
        )
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )

        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.SHIPMENT_TRACKING_SYNC,
                enabled = false,
            )
        }

        shipbobServiceApi.addTransaction(
            createShipbobShippingTransaction(shipmentId = shipmentId, amount = 10.0),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
            ),
        )

        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    @Test
    @RunJobs
    fun `job handler retries when shipment create lock is held`() {
        val shipmentId = 1
        val shipment = createShipbobOrderShippedPayloadShipment(
            id = shipmentId,
            orderId = 15949208,
        )
        val payload = createShipbobOrderShippedPayload(
            id = 15949208,
            orderNumber = brandOrderToken.id,
            referenceId = fulfillmentRequestToken1.id,
            shipments = listOf(shipment),
        )
        val job = ShipbobOrderShippedEventJob(
            event = ShipbobShippedEvent(payload),
            shipmentCosts = mapOf(
                shipmentId to ShipbobShipmentCost(amount = 10.0, currencyCode = "USD", surcharges = listOf()),
            ),
        )

        refreshableGlobalLock.tryAcquire(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken1),
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            jobPublisher.publish(job)
        }

        with(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single()) {
            assertThat(state).isEqualTo(RunState.NOT_READY)
            assertThat(retry).isTrue()
            assertThat(message).contains("ShipBob shipment create lock held for ${fulfillmentRequestToken1.id}")
        }
        assertThat(fulfillmentShipmentEventsService.getCreatedShipments()).isEmpty()
    }

    private fun registerFulfillmentShipment(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken1,
                shipmentToken = Token.generate<TokenType.SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = EXTERNAL_SHIPMENT_ID.toString(),
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
            )
        }
        fulfillmentShipmentEventsService.registerShipmentToken(
            FulfillmentVendor.SHIPBOB,
            EXTERNAL_SHIPMENT_ID.toString(),
            fulfillmentShipmentToken,
        )
    }
}
