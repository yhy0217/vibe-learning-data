package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.ShipbobReceivingOrderTestHelpers
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobReceivingFulfillmentCenter
import com.faire.vendor.shipbob.models.ShipbobWarehouseReceivingOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date

private const val WRO_ID = 100L
private const val BOX_ID = 501L
private const val FULFILLMENT_CENTER_ID = 10L
private const val EXTERNAL_FULFILLMENT_CENTER_ID = "10"
private const val LAST_UPDATED_MILLIS = 1_700_000_000_000L
private const val EXPECTED_ARRIVAL_MILLIS = 1_700_086_400_000L
private const val RECEIVING_ORDER_STATUS_AWAITING = "Awaiting"
private val UNUSED_FULFILLMENT_CENTER = ShipbobReceivingFulfillmentCenter(
    id = FULFILLMENT_CENTER_ID,
    name = null,
    address1 = null,
    address2 = null,
    city = null,
    country = null,
    email = null,
    phoneNumber = null,
    state = null,
    timezone = null,
    zipCode = null,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentBackfillInboundShipmentsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var handler: FulfillmentBackfillInboundShipmentsJobHandler

    @Inject
    private lateinit var enqueueHandler: FulfillmentEnqueueBackfillInboundShipmentsJobHandler

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setUp() {
        shipbobServiceApi.clearReceivingOrders()
        jobPublisher.clearJobs<FulfillmentBackfillInboundShipmentsJob>()
    }

    @Test
    fun `ingests an unfiltered page without a header GET and never publishes`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        seedFulfillmentCenter()
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(receivingBox()),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(FulfillmentBackfillInboundShipmentsJob(brandToken = brandToken))
        }

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobs<FulfillmentBackfillInboundShipmentsJob>()).isEmpty()
        assertThat(shipbobServiceApi.getReceivingOrderCallCount()).isEqualTo(0)
        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(1)
    }

    @Test
    fun `enqueue publishes a page job from the reported page count without fetching containers`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        shipbobServiceApi.addReceivingOrder(
            receivingOrder(),
            boxes = listOf(receivingBox()),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            enqueueHandler.handle(FulfillmentEnqueueBackfillInboundShipmentsJob(brandToken = brandToken))
        }

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(jobPublisher.publishedJobs<FulfillmentBackfillInboundShipmentsJob>().single()).isEqualTo(
            FulfillmentBackfillInboundShipmentsJob(brandToken = brandToken, page = 1),
        )
        assertThat(shipbobServiceApi.getReceivingOrderCallCount()).isEqualTo(0)
        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(0)
    }

    private fun seedFulfillmentCenter() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)
    }

    private fun receivingOrder(): ShipbobWarehouseReceivingOrder {
        return ShipbobReceivingOrderTestHelpers.createShipbobWarehouseReceivingOrder(
            id = WRO_ID,
            status = RECEIVING_ORDER_STATUS_AWAITING,
            insertDate = Date(LAST_UPDATED_MILLIS),
            lastUpdatedDate = Date(LAST_UPDATED_MILLIS),
            expectedArrivalDate = Date(EXPECTED_ARRIVAL_MILLIS),
            purchaseOrderNumber = null,
            boxLabelsUri = null,
            fulfillmentCenter = UNUSED_FULFILLMENT_CENTER,
        )
    }

    private fun receivingBox(): ShipbobReceivingBox {
        return ShipbobReceivingBox(
            boxId = BOX_ID,
            boxNumber = 1,
            boxStatus = RECEIVING_ORDER_STATUS_AWAITING,
            arrivedDate = null,
            countingStartedDate = null,
            receivedDate = null,
            trackingNumber = null,
            boxItems = null,
        )
    }
}
