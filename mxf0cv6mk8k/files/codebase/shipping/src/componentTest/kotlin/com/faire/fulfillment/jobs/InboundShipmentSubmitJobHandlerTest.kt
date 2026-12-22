package com.faire.fulfillment.jobs

import com.faire.common.TestRandomsModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.test.ResettableFake
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.jobs.InboundShipmentSubmitJob
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentContainer
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateInboundShipmentRequest
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFetchResult
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.BOX_LABELS_URI
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXPECTED_ARRIVAL_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_FULFILLMENT_CENTER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.PURCHASE_ORDER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.TRACKING_CODE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentContainerTracking
import com.faire.shipping.fulfillment.service.FulfillmentUpdateInboundShipmentTrackingRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test

private const val FIRST_CONTAINER_QUANTITY = 4
private const val SECOND_CONTAINER_QUANTITY = 3
private const val CARRIER = "UPS"
private const val TRACKING_OUTCOME_UNCLEAR_MESSAGE = "ShipBob box tracking update for an inbound shipment failed"
private const val TRACKING_RATE_LIMITED_MESSAGE = "ShipBob rate limited the box tracking for an inbound shipment"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentSubmitJobHandlerTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestRandomsModule(),
            FakeVendorClientModule,
        )
        .build()

    private object FakeVendorClientModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentVendorClient>().to<FakeInboundShipmentVendorClient>()
        }
    }

    @Inject
    private lateinit var handler: InboundShipmentSubmitJobHandler

    @Inject
    private lateinit var inboundShipmentVendorClient: FakeInboundShipmentVendorClient

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `sends a submitted shipment to the vendor in container order, saves the external id and attaches box ids`() {
        val inboundShipmentToken = seedInboundShipment()

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(inboundShipmentVendorClient.createCalls.single()).isEqualTo(
            EXTERNAL_FULFILLMENT_CENTER_ID to FulfillmentCreateInboundShipmentRequest(
                packageType = PackageType.BOX,
                packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
                expectedArrivalDate = EXPECTED_ARRIVAL_DATE,
                purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                containers = listOf(
                    FulfillmentCreateInboundShipmentContainer(
                        trackingCode = TRACKING_CODE,
                        items = listOf(FulfillmentCreateInboundShipmentItem(VENDOR_INVENTORY_ID, FIRST_CONTAINER_QUANTITY)),
                    ),
                    FulfillmentCreateInboundShipmentContainer(
                        trackingCode = null,
                        items = listOf(
                            FulfillmentCreateInboundShipmentItem(OTHER_VENDOR_INVENTORY_ID, SECOND_CONTAINER_QUANTITY),
                        ),
                    ),
                ),
            ),
        )
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(vendorId).isEqualTo(EXTERNAL_ID)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(associate { it.containerNumber to it.externalContainerId })
                .isEqualTo(mapOf(1 to externalContainerId(1), 2 to externalContainerId(2)))
        }
        assertSubmittedToAwaitingHistory(inboundShipmentToken)
    }

    @Test
    fun `sends the brand's carrier and the boxes that have tracking to the vendor after create`() {
        val inboundShipmentToken = seedInboundShipment(carrier = CARRIER)

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(inboundShipmentVendorClient.trackingCalls.single()).isEqualTo(
            EXTERNAL_ID to FulfillmentUpdateInboundShipmentTrackingRequest(
                carrierName = CARRIER,
                containers = listOf(
                    FulfillmentUpdateInboundShipmentContainerTracking(containerNumber = 1, trackingCode = TRACKING_CODE),
                ),
            ),
        )
    }

    @Test
    fun `sends no tracking to the vendor when the shipment has no carrier`() {
        val inboundShipmentToken = seedInboundShipment(carrier = null)

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(inboundShipmentVendorClient.trackingCalls).isEmpty()
    }

    @Test
    fun `sends no tracking to the vendor when the shipment's carrier is blank`() {
        val inboundShipmentToken = seedInboundShipment(carrier = " ")

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(inboundShipmentVendorClient.trackingCalls).isEmpty()
    }

    @Test
    fun `keeps the shipment AWAITING and attaches box ids when the vendor rejects the tracking`() {
        assertTrackingFailureStillIngests(
            FulfillmentVendorClientException.InboundShipmentTrackingRejected(
                trackingIssue = null,
                message = "Invalid box number(s): 3",
            ),
        )
    }

    @Test
    fun `keeps the shipment AWAITING and attaches box ids instead of deferring when the vendor rate limits the tracking`() {
        assertTrackingFailureStillIngests(FulfillmentVendorClientException.RateLimited())
        assertThat(TestErrorAppender.removeMessagesContaining(TRACKING_RATE_LIMITED_MESSAGE)).isTrue()
    }

    @Test
    fun `keeps the shipment AWAITING and attaches box ids when the tracking outcome is unclear`() {
        assertTrackingFailureStillIngests(IllegalStateException("ShipBob returned 503"))
        assertThat(TestErrorAppender.removeMessagesContaining(TRACKING_OUTCOME_UNCLEAR_MESSAGE)).isTrue()
    }

    @Test
    fun `clears the earlier submission error when a resubmitted shipment is sent to the vendor`() {
        val inboundShipmentToken = seedInboundShipment(
            lastSubmissionError = SubmissionError(
                issues = listOf(SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED)),
            ),
        )

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(lastSubmissionError).isNull()
            assertThat(lastSubmissionErrorAt).isNull()
        }
    }

    @Test
    fun `keeps the external id, labels link and AWAITING when the vendor rate limits the box fetch after create`() {
        val inboundShipmentToken = seedInboundShipment()
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        inboundShipmentVendorClient.nextFetchFailure = rateLimited

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.cause).isSameAs(rateLimited)
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(vendorId).isEqualTo(EXTERNAL_ID)
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(boxLabelsUri).isEqualTo(BOX_LABELS_URI)
        }
        assertSubmittedToAwaitingHistory(inboundShipmentToken)
    }

    @Test
    fun `skips a shipment that is not submitted, even when its items have no vendor inventory ids yet`() {
        val inboundShipmentToken = seedInboundShipment(status = Status.DRAFT, secondContainerVendorInventoryId = null)

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(inboundShipmentVendorClient.createCalls).isEmpty()
    }

    @Test
    fun `defers the job and keeps the shipment submitted when the vendor rate limits the create`() {
        val inboundShipmentToken = seedInboundShipment()
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        inboundShipmentVendorClient.nextCreateFailure = rateLimited

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        with(jobRun) {
            assertThat(retry).isTrue()
            assertThat(cause).isSameAs(rateLimited)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(vendorId).isNull()
            assertThat(status).isEqualTo(Status.SUBMITTED)
        }
    }

    @Test
    fun `defers the job and keeps the shipment submitted when ShipBob is temporarily unavailable for the create`() {
        val inboundShipmentToken = seedInboundShipment()
        val temporarilyUnavailable = FulfillmentVendorClientException.TemporarilyUnavailable("ShipBob returned HTTP 503")
        inboundShipmentVendorClient.nextCreateFailure = temporarilyUnavailable

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        with(jobRun) {
            assertThat(retry).isTrue()
            assertThat(cause).isSameAs(temporarilyUnavailable)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(vendorId).isNull()
            assertThat(status).isEqualTo(Status.SUBMITTED)
        }
    }

    @Test
    fun `aborts without calling the vendor when the shipment has no expected arrival date`() {
        val inboundShipmentToken = seedInboundShipment(expectedArrivalDate = null)

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).contains(inboundShipmentToken.toString())
        }
        assertThat(inboundShipmentVendorClient.createCalls).isEmpty()
    }

    @Test
    fun `marks the shipment failed with every rejection code when ShipBob rejects the create`() {
        val inboundShipmentToken = seedInboundShipment()
        inboundShipmentVendorClient.nextCreateFailure = FulfillmentVendorClientException.InboundShipmentRejected(
            rejectionCodes = listOf(
                FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED,
                FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID,
            ),
            message = "ShipBob rejected the receiving order with HTTP 422",
        )

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.FAILED)
            assertThat(vendorId).isNull()
            assertThat(lastSubmissionError).isEqualTo(
                SubmissionError(
                    issues = listOf(
                        SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED),
                        SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID),
                    ),
                ),
            )
            assertThat(lastSubmissionErrorAt).isEqualTo(clock.currentDateTime())
        }
        assertSingleStatusChange(inboundShipmentToken, toStatus = Status.FAILED)
    }

    @Test
    fun `leaves the shipment submitted and does not retry when the create outcome is unclear`() {
        val inboundShipmentToken = seedInboundShipment()
        inboundShipmentVendorClient.nextCreateFailure = IllegalStateException("ShipBob returned HTTP 500")

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.SUBMITTED)
            assertThat(lastSubmissionError).isNull()
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) { assertThat(this).isEmpty() }
        assertThat(
            TestErrorAppender.removeMessagesContaining("ShipBob create for an inbound shipment ended without a clear outcome"),
        ).isTrue()
    }

    @Test
    fun `leaves the shipment submitted and does not retry when the create fails with an unexpected error`() {
        val inboundShipmentToken = seedInboundShipment()
        inboundShipmentVendorClient.nextCreateFailure = NullPointerException("insertDate")

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.SUBMITTED)
        }
        assertThat(
            TestErrorAppender.removeMessagesContaining("ShipBob create for an inbound shipment ended without a clear outcome"),
        ).isTrue()
    }

    @Test
    fun `leaves the shipment submitted without retrying when saving the vendor id fails after create`() {
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = EXTERNAL_ID)
        val inboundShipmentToken = seedInboundShipment()

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(inboundShipmentVendorClient.createCalls).hasSize(1)
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.SUBMITTED)
            assertThat(vendorId).isNull()
        }
        assertThat(
            TestErrorAppender.removeMessagesContaining("ShipBob created an inbound shipment but saving its id failed"),
        ).isTrue()
    }

    private fun assertTrackingFailureStillIngests(trackingFailure: RuntimeException) {
        val inboundShipmentToken = seedInboundShipment(carrier = CARRIER)
        inboundShipmentVendorClient.nextTrackingFailure = trackingFailure

        val jobRun = handler.handle(InboundShipmentSubmitJob(inboundShipmentToken, brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(associate { it.containerNumber to it.externalContainerId })
                .isEqualTo(mapOf(1 to externalContainerId(1), 2 to externalContainerId(2)))
        }
        assertSubmittedToAwaitingHistory(inboundShipmentToken)
    }

    private fun assertSingleStatusChange(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>, toStatus: Status) {
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isEqualTo(Status.SUBMITTED)
                assertThat(this.toStatus).isEqualTo(toStatus)
            }
        }
    }

    private fun assertSubmittedToAwaitingHistory(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isEqualTo(Status.SUBMITTED)
                assertThat(toStatus).isEqualTo(Status.AWAITING)
                assertThat(recordedAt).isEqualTo(clock.currentInstant())
            }
        }
    }

    private fun seedInboundShipment(
        status: Status = Status.SUBMITTED,
        expectedArrivalDate: LocalDate? = EXPECTED_ARRIVAL_DATE,
        secondContainerVendorInventoryId: String? = OTHER_VENDOR_INVENTORY_ID,
        lastSubmissionError: SubmissionError? = null,
        carrier: String? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = status,
            createdVia = CreatedVia.BRAND_PORTAL,
            fulfillmentCenterToken = fulfillmentCenterDbSeeder.seed(
                externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID,
            ),
            expectedArrivalDate = expectedArrivalDate,
            purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
            lastSubmissionError = lastSubmissionError,
            lastSubmissionErrorAt = lastSubmissionError?.let { clock.currentDateTime() },
        )
        seedContainerWithItem(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
            carrier = carrier,
            trackingCode = null,
            vendorInventoryId = secondContainerVendorInventoryId,
            expectedQuantity = SECOND_CONTAINER_QUANTITY,
        )
        seedContainerWithItem(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 1,
            carrier = carrier,
            trackingCode = TRACKING_CODE,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            expectedQuantity = FIRST_CONTAINER_QUANTITY,
        )
        return inboundShipmentToken
    }

    private fun seedContainerWithItem(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerNumber: Int,
        carrier: String?,
        trackingCode: String?,
        vendorInventoryId: String?,
        expectedQuantity: Int,
    ) {
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
                inboundShipmentToken = inboundShipmentToken,
                containerNumber = containerNumber,
                carrier = carrier,
                trackingCode = trackingCode,
            ),
            vendorInventoryId = vendorInventoryId,
            expectedQuantity = expectedQuantity,
        )
    }
}

private fun externalContainerId(containerNumber: Int): String = "box_$containerNumber"

@Singleton
internal class FakeInboundShipmentVendorClient @Inject constructor() :
    FulfillmentVendorClient by mockk(relaxed = true),
    ResettableFake {
    val createCalls = mutableListOf<Pair<String, FulfillmentCreateInboundShipmentRequest>>()
    var nextCreateFailure: RuntimeException? = null
    var nextFetchFailure: FulfillmentVendorClientException? = null
    val trackingCalls = mutableListOf<Pair<String, FulfillmentUpdateInboundShipmentTrackingRequest>>()
    var nextTrackingFailure: RuntimeException? = null

    override fun createInboundShipment(
        brandToken: Token<BRAND>,
        vendorFulfillmentCenterId: String,
        request: FulfillmentCreateInboundShipmentRequest,
    ): FulfillmentInboundShipmentResponse {
        val createFailure = nextCreateFailure
        if (createFailure != null) {
            throw createFailure
        }

        createCalls += vendorFulfillmentCenterId to request
        return FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment()
    }

    override fun updateInboundShipmentTracking(
        brandToken: Token<BRAND>,
        vendorId: String,
        request: FulfillmentUpdateInboundShipmentTrackingRequest,
    ) {
        val trackingFailure = nextTrackingFailure
        if (trackingFailure != null) {
            throw trackingFailure
        }

        trackingCalls += vendorId to request
    }

    override fun fetchInboundShipmentContainers(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse,
    ): FulfillmentInboundShipmentFetchResult {
        val fetchFailure = nextFetchFailure
        if (fetchFailure != null) {
            throw fetchFailure
        }

        return FulfillmentInboundShipmentFetchResult(
            inboundShipment = inboundShipment,
            containers = createCalls.last().second.containers.mapIndexed { index, container ->
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = externalContainerId(index + 1),
                    containerNumber = index + 1,
                    trackingCode = container.trackingCode,
                    items = container.items.map { item ->
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            vendorInventoryId = item.vendorInventoryId,
                            expectedQuantity = item.quantity,
                        )
                    },
                )
            },
        )
    }

    override fun reset() {
        createCalls.clear()
        nextCreateFailure = null
        nextFetchFailure = null
        trackingCalls.clear()
        nextTrackingFailure = null
    }
}
