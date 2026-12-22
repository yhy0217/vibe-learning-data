package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentPollInboundShipmentsJob
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxPackagingType
import com.faire.vendor.shipbob.models.ShipbobReceivingFulfillmentCenter
import com.faire.vendor.shipbob.models.ShipbobReceivingPackageType
import com.faire.vendor.shipbob.models.ShipbobWarehouseReceivingOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date

private const val OPEN_WRO_ID = 100L
private const val COMPLETED_WRO_ID = 200L
private const val OPEN_BOX_ID = 501L
private const val COMPLETED_BOX_ID = 502L
private const val STALE_WRO_ID = 300L
private const val STALE_BOX_ID = 503L
private const val UNKNOWN_STATUS_WRO_ID = 400L
private const val UNKNOWN_STATUS_BOX_ID = 504L
private const val FULFILLMENT_CENTER_ID = 10L
private val EXTERNAL_FULFILLMENT_CENTER_ID = FULFILLMENT_CENTER_ID.toString()
private const val LAST_UPDATED_MILLIS = 1_700_000_000_000L
private const val EXPECTED_ARRIVAL_MILLIS = 1_700_086_400_000L
private const val RECEIVING_ORDER_STATUS_AWAITING = "Awaiting"
private const val RECEIVING_ORDER_STATUS_COMPLETED = "Completed"
private val SHIPBOB_FULFILLMENT_CENTER = ShipbobReceivingFulfillmentCenter(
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
internal class FulfillmentPollInboundShipmentsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var handler: FulfillmentPollInboundShipmentsJobHandler

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setUp() {
        shipbobServiceApi.clearReceivingOrders()
        jobPublisher.clearJobs<FulfillmentPollInboundShipmentsJob>()
    }

    @Test
    fun `ingests non-terminal WROs without a header GET or next job and skips completed ones`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        seedFulfillmentCenter()
        shipbobServiceApi.addReceivingOrder(
            stubReceivingOrder(id = OPEN_WRO_ID, status = RECEIVING_ORDER_STATUS_AWAITING),
            boxes = listOf(stubReceivingBox(OPEN_BOX_ID)),
        )
        shipbobServiceApi.addReceivingOrder(
            stubReceivingOrder(id = COMPLETED_WRO_ID, status = RECEIVING_ORDER_STATUS_COMPLETED),
            boxes = listOf(stubReceivingBox(COMPLETED_BOX_ID)),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(FulfillmentPollInboundShipmentsJob(brandToken = brandToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.publishedJobs<FulfillmentPollInboundShipmentsJob>()).isEmpty()
        assertThat(shipbobServiceApi.getReceivingOrderCallCount()).isEqualTo(0)
        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(1)

        transactor.callPrimaryReadOnly { session ->
            with(findInboundShipment(session, OPEN_WRO_ID)!!) {
                assertThat(status).isEqualTo(Status.AWAITING)
                assertThat(vendorStatus).isEqualTo(RECEIVING_ORDER_STATUS_AWAITING)
                assertThat(lastSyncedAt).isNotNull()
            }
            assertThat(findInboundShipment(session, COMPLETED_WRO_ID)).isNull()
        }
    }

    @Test
    fun `records an inbound shipment that completed since the last tick through the stale pass`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        seedFulfillmentCenter()
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = STALE_WRO_ID.toString())
        shipbobServiceApi.addReceivingOrder(
            stubReceivingOrder(id = STALE_WRO_ID, status = RECEIVING_ORDER_STATUS_COMPLETED),
            boxes = listOf(stubReceivingBox(STALE_BOX_ID)),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(FulfillmentPollInboundShipmentsJob(brandToken = brandToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(shipbobServiceApi.getReceivingOrderCallCount()).isEqualTo(0)
        assertThat(shipbobServiceApi.getReceivingOrderBoxesCallCount()).isEqualTo(1)

        transactor.callPrimaryReadOnly { session ->
            with(findInboundShipment(session, STALE_WRO_ID)!!) {
                assertThat(status).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
                assertThat(vendorStatus).isEqualTo(RECEIVING_ORDER_STATUS_COMPLETED)
                assertThat(lastSyncedAt).isNotNull()
            }
        }
    }

    @Test
    fun `re-polls a row stored in a status we do not model`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        seedFulfillmentCenter()
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.STATUS_UNKNOWN,
            externalId = UNKNOWN_STATUS_WRO_ID.toString(),
        )
        shipbobServiceApi.addReceivingOrder(
            stubReceivingOrder(id = UNKNOWN_STATUS_WRO_ID, status = RECEIVING_ORDER_STATUS_COMPLETED),
            boxes = listOf(stubReceivingBox(UNKNOWN_STATUS_BOX_ID)),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(FulfillmentPollInboundShipmentsJob(brandToken = brandToken))
        }

        assertThat(result.state).isEqualTo(RunState.DONE)
        transactor.callPrimaryReadOnly { session ->
            assertThat(findInboundShipment(session, UNKNOWN_STATUS_WRO_ID)!!.status)
                .isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
        }
    }

    private fun findInboundShipment(session: ReadSession, wroId: Long): DbFulfillmentInboundShipment? {
        return FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            vendorId = wroId.toString(),
        )
    }

    private fun seedFulfillmentCenter() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)
    }

    private fun stubReceivingOrder(id: Long, status: String): ShipbobWarehouseReceivingOrder {
        return ShipbobWarehouseReceivingOrder(
            id = id,
            status = status,
            insertDate = Date(LAST_UPDATED_MILLIS),
            lastUpdatedDate = Date(LAST_UPDATED_MILLIS),
            expectedArrivalDate = Date(EXPECTED_ARRIVAL_MILLIS),
            packageType = ShipbobReceivingPackageType.PACKAGE,
            boxPackagingType = ShipbobReceivingBoxPackagingType.EVERYTHING_IN_ONE_BOX,
            purchaseOrderNumber = null,
            boxLabelsUri = null,
            externalSyncTimestamp = null,
            fulfillmentCenter = SHIPBOB_FULFILLMENT_CENTER,
            inventoryQuantities = null,
            statusHistory = null,
        )
    }

    private fun stubReceivingBox(boxId: Long): ShipbobReceivingBox {
        return ShipbobReceivingBox(
            boxId = boxId,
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
