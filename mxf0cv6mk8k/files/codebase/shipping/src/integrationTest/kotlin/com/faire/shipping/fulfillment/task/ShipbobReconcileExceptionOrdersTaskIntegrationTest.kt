package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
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
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobGetOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobChannel
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val IN_PROGRESS_ORDER_ID = 1001L
private const val MISSING_ORDER_ID = 2002L
private const val BRAND_WITHOUT_CREDENTIALS_ORDER_ID = 3003L
private const val EXCEPTION_ORDER_ID = 4004L
private const val IMPORT_REVIEW_ORDER_ID = 5005L
private const val FULFILLED_ORDER_ID = 6006L
private const val CANCELLED_ORDER_ID = 7007L
private const val UNRECOGNISED_STATUS_ORDER_ID = 8008L
private const val ON_HOLD_ORDER_ID = 9009L
private const val ON_HOLD_SHIPMENT_ID = 9010L
private const val FULFILLED_ON_HOLD_ORDER_ID = 9011L
private const val FULFILLED_ON_HOLD_SHIPMENT_ID = 9012L
private const val ALREADY_SHIPPED_ORDER_ID = 9013L
private const val FINISHED_BRAND_ORDER_ID = 9014L

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobReconcileExceptionOrdersTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    private lateinit var dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    private val brandToken = Token.generate<BRAND>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        shipbobServiceApi.addChannel(
            ShipbobChannel(id = 123, name = "Faire", applicationName = "Fulfilled By Faire (Faire)", scopes = null),
        )
        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandOrderToken,
            brandToken = brandToken,
        )
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access-token"),
                refreshToken = null,
                accessTokenExpiresAt = clock.currentDateTime().plusDays(1),
                refreshTokenExpiresAt = null,
            )
        }
    }

    @Test
    fun `queues reconcile for processing and missing orders while another brand's lookup fails`() {
        val brandWithoutCredentialsOrderToken = Token.generate<BRAND_ORDER>()
        shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            token = brandWithoutCredentialsOrderToken,
            brandToken = Token.generate<BRAND>(),
        )
        createExceptionRequest(
            orderId = BRAND_WITHOUT_CREDENTIALS_ORDER_ID,
            sourceBrandOrderToken = brandWithoutCredentialsOrderToken,
        )
        clock.advance(Duration.ofMinutes(1))
        val inProgressRequestToken = createExceptionRequest(orderId = IN_PROGRESS_ORDER_ID)
        val missingRequestToken = createExceptionRequest(orderId = MISSING_ORDER_ID)
        addShipbobOrder(inProgressRequestToken, IN_PROGRESS_ORDER_ID, ShipbobOrderStatus.PROCESSING)

        taskRunner.runTask<ShipbobReconcileExceptionOrdersTask>()

        assertThat(publishedReconcileRequestTokens())
            .containsExactlyInAnyOrder(inProgressRequestToken, missingRequestToken)
    }

    @Test
    fun `skips orders still in exception, import review, or with an unrecognised status`() {
        val exceptionRequestToken = createExceptionRequest(orderId = EXCEPTION_ORDER_ID)
        val importReviewRequestToken = createExceptionRequest(orderId = IMPORT_REVIEW_ORDER_ID)
        val unknownStatusRequestToken = createExceptionRequest(orderId = UNRECOGNISED_STATUS_ORDER_ID)
        addShipbobOrder(exceptionRequestToken, EXCEPTION_ORDER_ID, ShipbobOrderStatus.EXCEPTION)
        addShipbobOrder(importReviewRequestToken, IMPORT_REVIEW_ORDER_ID, ShipbobOrderStatus.IMPORT_REVIEW)
        addShipbobOrder(unknownStatusRequestToken, UNRECOGNISED_STATUS_ORDER_ID, status = null)

        taskRunner.runTask<ShipbobReconcileExceptionOrdersTask>()

        assertThat(publishedReconcileRequestTokens()).isEmpty()
    }

    @Test
    fun `queues reconcile for fulfilled and cancelled orders`() {
        val fulfilledRequestToken = createExceptionRequest(orderId = FULFILLED_ORDER_ID)
        val cancelledRequestToken = createExceptionRequest(orderId = CANCELLED_ORDER_ID)
        addShipbobOrder(fulfilledRequestToken, FULFILLED_ORDER_ID, ShipbobOrderStatus.FULFILLED)
        addShipbobOrder(cancelledRequestToken, CANCELLED_ORDER_ID, ShipbobOrderStatus.CANCELLED)

        taskRunner.runTask<ShipbobReconcileExceptionOrdersTask>()

        assertThat(publishedReconcileRequestTokens())
            .containsExactlyInAnyOrder(fulfilledRequestToken, cancelledRequestToken)
    }

    @Test
    fun `skips orders with an on hold shipment even when the order shows processing or fulfilled`() {
        val processingOnHoldRequestToken = createExceptionRequest(orderId = ON_HOLD_ORDER_ID)
        val fulfilledOnHoldRequestToken = createExceptionRequest(orderId = FULFILLED_ON_HOLD_ORDER_ID)
        addShipbobOrder(
            requestToken = processingOnHoldRequestToken,
            orderId = ON_HOLD_ORDER_ID,
            status = ShipbobOrderStatus.PROCESSING,
            shipmentId = ON_HOLD_SHIPMENT_ID,
            shipmentStatus = ShipbobShipmentStatus.ON_HOLD,
        )
        addShipbobOrder(
            requestToken = fulfilledOnHoldRequestToken,
            orderId = FULFILLED_ON_HOLD_ORDER_ID,
            status = ShipbobOrderStatus.FULFILLED,
            shipmentId = FULFILLED_ON_HOLD_SHIPMENT_ID,
            shipmentStatus = ShipbobShipmentStatus.ON_HOLD,
        )

        taskRunner.runTask<ShipbobReconcileExceptionOrdersTask>()

        assertThat(publishedReconcileRequestTokens()).isEmpty()
    }

    @Test
    fun `skips requests that already have a fulfillment shipment or whose brand order is finished`() {
        val shippedRequestToken = createExceptionRequest(orderId = ALREADY_SHIPPED_ORDER_ID)
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = shippedRequestToken,
                shipmentToken = Token.generate<SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.DELIVERED,
            )
        }
        addShipbobOrder(shippedRequestToken, ALREADY_SHIPPED_ORDER_ID, ShipbobOrderStatus.FULFILLED)

        val finishedBrandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = brandToken,
            state = BrandOrder.State.DELIVERED,
        )
        val finishedRequestToken = createExceptionRequest(
            orderId = FINISHED_BRAND_ORDER_ID,
            sourceBrandOrderToken = finishedBrandOrderToken,
        )
        addShipbobOrder(finishedRequestToken, FINISHED_BRAND_ORDER_ID, ShipbobOrderStatus.FULFILLED)

        taskRunner.runTask<ShipbobReconcileExceptionOrdersTask>()

        assertThat(publishedReconcileRequestTokens()).isEmpty()
    }

    private fun publishedReconcileRequestTokens(): List<Token<FULFILLMENT_REQUEST>> {
        return jobPublisher.takePublishedJobs<ShipbobReconcileStuckOrderJob>().map { it.fulfillmentRequestToken }
    }

    private fun addShipbobOrder(
        requestToken: Token<FULFILLMENT_REQUEST>,
        orderId: Long,
        status: ShipbobOrderStatus?,
        shipmentId: Long? = null,
        shipmentStatus: ShipbobShipmentStatus? = null,
    ) {
        val shipments = if (shipmentId != null && shipmentStatus != null) {
            listOf(
                ShipbobGetOrderTestHelpers.createShipbobShipment(
                    id = shipmentId,
                    orderId = orderId,
                    status = shipmentStatus,
                ),
            )
        } else {
            listOf()
        }
        shipbobServiceApi.addOrder(
            ShipbobGetOrderTestHelpers.createShipbobGetOrderResponse(
                id = orderId,
                referenceId = requestToken.id,
                status = status,
                shipments = shipments,
            ),
        )
    }

    private fun createExceptionRequest(
        orderId: Long,
        sourceBrandOrderToken: Token<BRAND_ORDER> = brandOrderToken,
    ): Token<FULFILLMENT_REQUEST> {
        val addressToken = shippingAddressSeeder.create()
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = addressToken,
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, "USD"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = orderId.toString(),
                sourceOrderReferenceId = sourceBrandOrderToken.id,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.VENDOR_EXCEPTION,
                pushedAt = clock.currentDateTime(),
            ).token
        }
    }
}
