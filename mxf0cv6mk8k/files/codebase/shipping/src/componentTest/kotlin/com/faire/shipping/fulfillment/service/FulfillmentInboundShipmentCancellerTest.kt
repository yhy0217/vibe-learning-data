package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.api.isUnavailable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_FULFILLMENT_CENTER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_ID
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException
import kotlin.concurrent.thread
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

private const val CANCELLED_VENDOR_STATUS = "Cancelled"
private const val ARRIVED_VENDOR_STATUS = "Arrived"
private const val AWAITING_VENDOR_STATUS = "Awaiting"
private const val OTHER_BRAND_EXTERNAL_ID = "wro_456"
private const val CANCEL_REJECTED_MESSAGE = "ShipBob rejected the cancel for receiving order wro_123 (HTTP 422)"
private val CANCELLED_AT = DateTime(2026, 11, 24, 15, 35)
private val ARRIVED_AT = DateTime(2026, 11, 24, 16, 0)
private val REFRESHED_AT = DateTime(2026, 11, 24, 16, 30)
private val DELETED_AT = DateTime(2026, 11, 3, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentCancellerTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            MockVendorClientModule,
            NoopStringTranslatorModule,
        )
        .build()

    private object MockVendorClientModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentVendorClient>().toInstance(mockk())
        }
    }

    @Inject
    private lateinit var canceller: FulfillmentInboundShipmentCanceller

    @Inject
    private lateinit var fulfillmentVendorClient: FulfillmentVendorClient

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @Before
    fun setUp() {
        clearMocks(fulfillmentVendorClient)
    }

    @Test
    fun `cancels an awaiting shipment and its containers and records the status change`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every { fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID) } returns cancelledVendorShipment()

        canceller.cancel(brandToken, inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.CANCELLED)
            assertThat(vendorStatus).isEqualTo(CANCELLED_VENDOR_STATUS)
            assertThat(cancelledAt).isEqualTo(CANCELLED_AT)
            assertThat(vendorLastUpdatedAt).isEqualTo(CANCELLED_AT)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.status }).containsExactly(ContainerStatus.CANCELLED, ContainerStatus.CANCELLED)
            assertThat(map { it.vendorStatus }).containsExactly(CANCELLED_VENDOR_STATUS, CANCELLED_VENDOR_STATUS)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isEqualTo(Status.AWAITING)
                assertThat(toStatus).isEqualTo(Status.CANCELLED)
                assertThat(vendorStatus).isEqualTo(CANCELLED_VENDOR_STATUS)
            }
        }
    }

    @Test
    fun `records the current time as cancelled at when the vendor response has none`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every { fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID) } returns
            cancelledVendorShipment(cancelledAt = null)

        canceller.cancel(brandToken, inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.CANCELLED)
            assertThat(cancelledAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `cancels a shipment created in ShipBob`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers(createdVia = CreatedVia.VENDOR_PORTAL)
        every { fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID) } returns cancelledVendorShipment()

        canceller.cancel(brandToken, inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.CANCELLED)
        }
    }

    @Test
    fun `returns without calling the vendor for an already cancelled shipment`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.CANCELLED,
            externalId = EXTERNAL_ID,
        )

        assertThatCode { canceller.cancel(brandToken, inboundShipmentToken) }.doesNotThrowAnyException()
    }

    @Test
    fun `throws conflict without calling the vendor for a shipment that is not awaiting`() {
        val draftToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = brandToken)
        val failedToken = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.FAILED)
        val submittedToken = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.SUBMITTED)
        val arrivedToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.ARRIVED,
            externalId = EXTERNAL_ID,
        )

        assertThatThrownBy { canceller.cancel(brandToken, draftToken) }
            .isConflict("Inbound shipment is DRAFT and can't be cancelled")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE)
        assertThatThrownBy { canceller.cancel(brandToken, failedToken) }
            .isConflict("Inbound shipment is FAILED and can't be cancelled")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE)
        assertThatThrownBy { canceller.cancel(brandToken, submittedToken) }
            .isConflict("Inbound shipment is still being submitted to the vendor and can't be cancelled yet")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.SUBMISSION_IN_PROGRESS)
        assertThatThrownBy { canceller.cancel(brandToken, arrivedToken) }
            .isConflict("Inbound shipment is ARRIVED and can't be cancelled")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE)
    }

    @Test
    fun `throws without calling the vendor for an awaiting shipment with no vendor id`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.AWAITING)

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("Awaiting inbound shipment $inboundShipmentToken has no vendor id")
    }

    @Test
    fun `throws not found for another brand's or a deleted shipment`() {
        val otherBrandToken = fulfillmentInboundShipmentDbSeeder.seed(externalId = OTHER_BRAND_EXTERNAL_ID)
        val deletedToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            externalId = EXTERNAL_ID,
            deletedAt = DELETED_AT,
        )

        assertThatThrownBy { canceller.cancel(brandToken, otherBrandToken) }
            .isNotFound("Inbound shipment not found")
        assertThatThrownBy { canceller.cancel(brandToken, deletedToken) }
            .isNotFound("Inbound shipment not found")
    }

    @Test
    fun `refreshes the shipment from the vendor and throws conflict when the vendor rejects the cancel`() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.InboundShipmentCancelRejected(cancelIssue = null, message = CANCEL_REJECTED_MESSAGE)
        every { fulfillmentVendorClient.fetchInboundShipment(brandToken, EXTERNAL_ID) } returns arrivedFetchResult()

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isConflict("Vendor rejected the inbound shipment cancel with NO_LONGER_CANCELLABLE")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.ARRIVED)
            assertThat(vendorStatus).isEqualTo(ARRIVED_VENDOR_STATUS)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
    }

    @Test
    fun `throws a contact support conflict when the vendor rejects the cancel but the shipment is still awaiting`() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.InboundShipmentCancelRejected(cancelIssue = null, message = CANCEL_REJECTED_MESSAGE)
        every { fulfillmentVendorClient.fetchInboundShipment(brandToken, EXTERNAL_ID) } returns awaitingFetchResult()

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isConflict("Vendor rejected the inbound shipment cancel with CONTACT_SUPPORT")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `throws a contact support conflict when the refresh after a rejected cancel fails`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.InboundShipmentCancelRejected(cancelIssue = null, message = CANCEL_REJECTED_MESSAGE)
        every {
            fulfillmentVendorClient.fetchInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.RateLimited()

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isConflict("Vendor rejected the inbound shipment cancel with CONTACT_SUPPORT")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `throws a contact support conflict when the refresh after a rejected cancel fails with a persistence error`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.InboundShipmentCancelRejected(cancelIssue = null, message = CANCEL_REJECTED_MESSAGE)
        every {
            fulfillmentVendorClient.fetchInboundShipment(brandToken, EXTERNAL_ID)
        } throws PersistenceException("Lock wait timeout exceeded")

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isConflict("Vendor rejected the inbound shipment cancel with CONTACT_SUPPORT")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `uses the cancel issue the vendor reported over the refreshed status`() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.InboundShipmentCancelRejected(
            cancelIssue = FulfillmentInboundShipmentCancelIssue.SHIPPING_LABELS_PURCHASED,
            message = CANCEL_REJECTED_MESSAGE,
        )
        every { fulfillmentVendorClient.fetchInboundShipment(brandToken, EXTERNAL_ID) } returns awaitingFetchResult()

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isConflict("Vendor rejected the inbound shipment cancel with SHIPPING_LABELS_PURCHASED")
            .hasCancelIssue(FulfillmentInboundShipmentCancelIssue.SHIPPING_LABELS_PURCHASED)

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `throws service unavailable and leaves the shipment awaiting when the vendor rate limits the cancel`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.RateLimited()

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isUnavailable("Too many requests to the fulfillment partner, try again in a minute")

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `throws service unavailable and leaves the shipment awaiting when the vendor is temporarily unavailable`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID)
        } throws FulfillmentVendorClientException.TemporarilyUnavailable(message = "ShipBob returned 503")

        assertThatThrownBy { canceller.cancel(brandToken, inboundShipmentToken) }
            .isUnavailable("The fulfillment partner is unavailable, try again in a minute")

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
        }
    }

    @Test
    fun `skips the write when the shipment left awaiting while the vendor cancelled it`() {
        val inboundShipmentToken = seedAwaitingShipmentWithContainers()
        every { fulfillmentVendorClient.cancelInboundShipment(brandToken, EXTERNAL_ID) } answers {
            markCancelledOutsideTheCanceller(inboundShipmentToken)
            cancelledVendorShipment()
        }

        canceller.cancel(brandToken, inboundShipmentToken)

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.status }).containsOnly(ContainerStatus.AWAITING)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
    }

    private fun seedAwaitingShipmentWithContainers(
        createdVia: CreatedVia = CreatedVia.BRAND_PORTAL,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            createdVia = createdVia,
            externalId = EXTERNAL_ID,
        )
        fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken, containerNumber = 1)
        fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken, containerNumber = 2)
        return inboundShipmentToken
    }

    private fun markCancelledOutsideTheCanceller(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        thread { markCancelled(inboundShipmentToken) }.join()
    }

    private fun markCancelled(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        transactor.callPrimary { session ->
            val dbInboundShipment = FulfillmentInboundShipmentQueries.findByToken(session, inboundShipmentToken)
            dbInboundShipment.markCancelled(
                vendorStatus = CANCELLED_VENDOR_STATUS,
                cancelledAt = CANCELLED_AT,
                vendorLastUpdatedAt = CANCELLED_AT,
            )
            session.update(dbInboundShipment)
        }
    }

    private fun cancelledVendorShipment(cancelledAt: DateTime? = CANCELLED_AT): FulfillmentInboundShipmentResponse =
        FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
            status = Status.CANCELLED,
            vendorStatus = CANCELLED_VENDOR_STATUS,
            vendorLastUpdatedAt = CANCELLED_AT,
            cancelledAt = cancelledAt,
        )

    private fun AbstractThrowableAssert<*, *>.hasCancelIssue(
        cancelIssue: FulfillmentInboundShipmentCancelIssue,
    ): AbstractThrowableAssert<*, *> = satisfies({ exception ->
        assertThat((exception as ApiException).error.localizedMessage).isEqualTo(cancelIssue.localizationKey)
    })

    private fun awaitingFetchResult(): FulfillmentInboundShipmentFetchResult = FulfillmentInboundShipmentFetchResult(
        inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
            status = Status.AWAITING,
            vendorStatus = AWAITING_VENDOR_STATUS,
            vendorLastUpdatedAt = REFRESHED_AT,
        ),
        containers = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                status = ContainerStatus.AWAITING,
                vendorStatus = AWAITING_VENDOR_STATUS,
            ),
        ),
    )

    private fun arrivedFetchResult(): FulfillmentInboundShipmentFetchResult = FulfillmentInboundShipmentFetchResult(
        inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
            status = Status.ARRIVED,
            vendorStatus = ARRIVED_VENDOR_STATUS,
            vendorLastUpdatedAt = ARRIVED_AT,
            arrivedAt = ARRIVED_AT,
        ),
        containers = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                status = ContainerStatus.ARRIVED,
                vendorStatus = ARRIVED_VENDOR_STATUS,
                arrivedAt = ARRIVED_AT,
            ),
        ),
    )
}
