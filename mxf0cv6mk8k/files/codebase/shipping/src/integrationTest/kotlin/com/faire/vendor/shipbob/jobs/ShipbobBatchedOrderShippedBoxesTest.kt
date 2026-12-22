package com.faire.vendor.shipbob.jobs

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.fulfillment.client.FakeBackendShipmentFulfillmentClient
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.jobs.ShipbobShippedEvent
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentRequestService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.ParsedFulfillmentItem
import com.faire.shipping.fulfillment.service.RealFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayload
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadInventoryItem
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadProduct
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.service.shipbob.createShipbobOrderShippedPayloadTracking
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.RunJobs
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FIRST_SHIPBOB_SHIPMENT_ID = 101
private const val SECOND_SHIPBOB_SHIPMENT_ID = 102
private const val SHIPBOB_ORDER_ID = 15949208
private const val BRAND_ORDER_COUNT = 2
private const val FIRST_BOX_TRACKING_NUMBER = "9400100000000000000001"
private const val SECOND_BOX_TRACKING_NUMBER = "1Z99999999999999999"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobBatchedOrderShippedBoxesTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(
                Modules.override(TestShippingCrdbAppModule(useProbeOnlyMysqlTransactor = true)).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<FulfillmentShipmentEventsService>().to<RealFulfillmentShipmentEventsService>()
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var fulfillmentRequestService: FulfillmentRequestService

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var backendShipmentFulfillmentClient: FakeBackendShipmentFulfillmentClient

    private val fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>()
    private val firstBoxProductOptionToken = Token.generate<PRODUCT_OPTION>()
    private val secondBoxProductOptionToken = Token.generate<PRODUCT_OPTION>()

    private lateinit var fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>

    @BeforeEach
    fun setUp() {
        jobResultsTracker.trackResultsFor<ShipbobOrderShippedEventJob>()
        backendShipmentFulfillmentClient.setBrandOrderCount(fulfillmentOrderToken, BRAND_ORDER_COUNT)

        transactor.callPrimary { session ->
            listOf(firstBoxProductOptionToken, secondBoxProductOptionToken).forEach { productOptionToken ->
                dbFulfillmentProductVendorMatchesFactory.create(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productToken = Token.generate<PRODUCT>(),
                    productOptionToken = productOptionToken,
                    vendorProductId = "vendor-product-${productOptionToken.id}",
                    vendorInventoryId = "vendor-inventory-${productOptionToken.id}",
                    syncedAt = clock.currentDateTime(),
                )
            }
        }

        fulfillmentRequestToken = fulfillmentRequestService.createFulfillmentRequestWithFulfillmentOrder(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressSeeder.create(),
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10000, CurrencyUnit.USD.toString()),
            fulfillmentItems = listOf(
                ParsedFulfillmentItem(productOptionToken = firstBoxProductOptionToken, quantity = 3),
                ParsedFulfillmentItem(productOptionToken = secondBoxProductOptionToken, quantity = 2),
            ),
            sourceOrderReferenceId = fulfillmentOrderToken.id,
            recipientName = "Test Recipient",
        )
    }

    @Test
    @RunJobs
    fun `one shipped message with two boxes creates both boxes' backend shipments in one call before linking each box`() {
        publishTwoBoxShippedMessage()

        val calls = backendShipmentFulfillmentClient.getCreateShipmentsCalls(fulfillmentOrderToken)
        assertThat(calls.map { it.trackingNumbers })
            .containsExactly(
                listOf(FIRST_BOX_TRACKING_NUMBER, SECOND_BOX_TRACKING_NUMBER),
                listOf(FIRST_BOX_TRACKING_NUMBER),
                listOf(SECOND_BOX_TRACKING_NUMBER),
            )
        assertThat(calls.map { call -> call.shipmentsForFulfillment.map { it.productOptionTokens } })
            .containsExactly(
                listOf(listOf(firstBoxProductOptionToken.id), listOf(secondBoxProductOptionToken.id)),
                listOf(listOf(firstBoxProductOptionToken.id)),
                listOf(listOf(secondBoxProductOptionToken.id)),
            )
        assertEachBoxIsLinkedToItsOwnBackendShipments()
    }

    private fun publishTwoBoxShippedMessage() {
        val payload = createShipbobOrderShippedPayload(
            id = SHIPBOB_ORDER_ID,
            orderNumber = fulfillmentOrderToken.id,
            referenceId = fulfillmentRequestToken.id,
            shipments = listOf(
                createShipbobOrderShippedPayloadShipment(
                    id = FIRST_SHIPBOB_SHIPMENT_ID,
                    orderId = SHIPBOB_ORDER_ID,
                    tracking = createShipbobOrderShippedPayloadTracking(
                        carrier = "USPS",
                        trackingNumber = FIRST_BOX_TRACKING_NUMBER,
                    ),
                    products = listOf(
                        createShipbobOrderShippedPayloadProduct(
                            referenceId = firstBoxProductOptionToken.id,
                            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 3)),
                        ),
                    ),
                ),
                createShipbobOrderShippedPayloadShipment(
                    id = SECOND_SHIPBOB_SHIPMENT_ID,
                    orderId = SHIPBOB_ORDER_ID,
                    tracking = createShipbobOrderShippedPayloadTracking(
                        carrier = "UPS",
                        trackingNumber = SECOND_BOX_TRACKING_NUMBER,
                    ),
                    products = listOf(
                        createShipbobOrderShippedPayloadProduct(
                            id = 2,
                            referenceId = secondBoxProductOptionToken.id,
                            inventoryItems = listOf(createShipbobOrderShippedPayloadInventoryItem(quantity = 2)),
                        ),
                    ),
                ),
            ),
        )

        jobPublisher.publish(
            ShipbobOrderShippedEventJob(
                event = ShipbobShippedEvent(payload),
                shipmentCosts = mapOf(
                    FIRST_SHIPBOB_SHIPMENT_ID to ShipbobShipmentCost(
                        amount = 8.0,
                        currencyCode = "USD",
                        surcharges = listOf(),
                    ),
                    SECOND_SHIPBOB_SHIPMENT_ID to ShipbobShipmentCost(
                        amount = 5.0,
                        currencyCode = "USD",
                        surcharges = listOf(),
                    ),
                ),
            ),
        )

        assertThat(jobResultsTracker.getJobRunResults<ShipbobOrderShippedEventJob>().single().succeeded).isTrue()
    }

    private fun assertEachBoxIsLinkedToItsOwnBackendShipments() {
        val backendShipmentTokens = backendShipmentFulfillmentClient.getCreatedShipmentTokens(fulfillmentOrderToken)
        assertThat(backendShipmentTokens).hasSize(BRAND_ORDER_COUNT * 2)

        val boxRecordsByExternalShipmentId = transactor.callReplicaReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .associateBy { it.externalShipmentId }
        }
        assertThat(boxRecordsByExternalShipmentId.keys)
            .containsExactlyInAnyOrder(
                FIRST_SHIPBOB_SHIPMENT_ID.toString(),
                SECOND_SHIPBOB_SHIPMENT_ID.toString(),
            )

        with(boxRecordsByExternalShipmentId.getValue(FIRST_SHIPBOB_SHIPMENT_ID.toString())) {
            assertThat(trackingCode).isEqualTo(FIRST_BOX_TRACKING_NUMBER)
            assertThat(carrier).isEqualTo("USPS")
            assertThat(fulfillmentCost).isEqualTo(moneyOf(8_00, CurrencyUnit.USD))
            assertThat(shipmentToken).isEqualTo(backendShipmentTokens[0])
        }
        with(boxRecordsByExternalShipmentId.getValue(SECOND_SHIPBOB_SHIPMENT_ID.toString())) {
            assertThat(trackingCode).isEqualTo(SECOND_BOX_TRACKING_NUMBER)
            assertThat(carrier).isEqualTo("UPS")
            assertThat(fulfillmentCost).isEqualTo(moneyOf(5_00, CurrencyUnit.USD))
            assertThat(shipmentToken).isEqualTo(backendShipmentTokens[BRAND_ORDER_COUNT])
        }
    }
}
