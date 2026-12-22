package com.faire.shipping.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status.available_for_pickup
import com.faire.proto.easypost.EasyPostTracker.Status.cancelled
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTracker.Status.error
import com.faire.proto.easypost.EasyPostTracker.Status.failure
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTracker.Status.pre_transit
import com.faire.proto.easypost.EasyPostTracker.Status.return_to_sender
import com.faire.proto.easypost.EasyPostTracker.Status.unknown
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.RunJobs
import com.faire.vendor.easypost.FakeEasyPostFail
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.EasyPostEndpoints.GET_TRACKER
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_DELIVERED
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_FAILURE
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_IN_TRANSIT
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_RETURN
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_UNKNOWN
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SHIPMENT_COST_CENTS = 15_00L

private const val TRACKER_NOT_FOUND_BODY =
    """{"error":{"code":"TRACKER.NOT_FOUND","message":"The tracker(s) could not be found.","errors":[]}}"""

/**
 * Verifies the EasyPost tracking-code -> shipment-state mapping driven by [UpdateOrderShipmentJobHandler],
 * end-to-end through the real EasyPost tracking stack backed by [FakeEasyPostServiceApi] and the real event/job
 * pipeline (`@RunJobs`).
 *
 * This is the `:shipping` counterpart of the deleted monolith `MonolithUpdateOrderShipmentJobHandlerTest`: the tracker
 * and shipment-level steps/assertions are preserved (now against [DbShippingShipment]), including `updatedAt` and
 * tracker-timestamp comparisons. Only the brand-order-level concerns (financial events, retailer prices, brand-order
 * state) are dropped, as `:shipping` does not own them; the brand-reported shipment cost is still asserted.
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class UpdateOrderShipmentJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var handler: UpdateOrderShipmentJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `Aramex aliases stay untracked and preserve the brand-provided carrier`() {
        settingsMutator.writeSingleValue(CARRIERS_TO_SKIP_TRACKER_DETECTION_FOR, setOf("Aramex"))
        val shipmentToken = createShipment(
            trackingCode = FAKE_TRACKING_CODE_IN_TRANSIT,
            brandProvidedCarrier = "Aramex Exp DEL",
        )

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            with(ShippingShipmentQueries.findByToken(session, shipmentToken)) {
                assertThat(provider).isNull()
                assertThat(brandProvidedShippingProviderName).isEqualTo("Aramex Exp DEL")
                assertThat(trackerCreationFailedAt).isEqualTo(clock.currentDateTime())
            }
            assertThat(mostValidShipmentTracker(session, shipmentToken)).isNull()
        }
    }

    @Test
    @RunJobs
    fun `shipment tracker is correctly created and updated when using ShipmentTrackingService`() {
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_DELIVERED, provider = ShipmentCarrier.UPS)

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.reportedCostBrandMinor).isEqualTo(SHIPMENT_COST_CENTS)
            with(mostValidShipmentTracker(session, shipmentToken)!!) {
                assertThat(trackingCode).isEqualTo(FAKE_TRACKING_CODE_DELIVERED)
                assertThat(status).isEqualTo(TrackingStatus.DELIVERED)
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
            }
            with(dbShipment.easyPostTracker!!) {
                assertThat(tracking_code).isEqualTo(FAKE_TRACKING_CODE_DELIVERED)
                assertThat(status).isEqualTo(delivered)
                assertThat(carrier).isEqualTo("UPS")
            }
        }
    }

    @Test
    @RunJobs
    fun `USPS tracker advances a DHL eCommerce shipment without changing its carrier`() {
        val trackingCode = "420954489312345678901234567890"
        val shipmentToken = createShipment(trackingCode, provider = ShipmentCarrier.DHL_ECOMMERCE)
        easyPostServiceApi.fakeNextCreateTrackerStatus(in_transit)

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            with(ShippingShipmentQueries.findByToken(session, shipmentToken)) {
                assertThat(provider).isEqualTo(ShipmentCarrier.DHL_ECOMMERCE)
                assertThat(this.trackingCode).isEqualTo(trackingCode)
                assertThat(inTransitAt).isNotNull()
                assertThat(easyPostTracker!!.carrier).isEqualTo(ShipmentCarrier.USPS.easyPostName)
            }
            assertThat(mostValidShipmentTracker(session, shipmentToken)!!.carrier).isEqualTo(ShipmentTrackingCarrier.USPS)
        }
    }

    @Test
    @RunJobs
    fun `tracker created during the run with a valid status is not read back`() {
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_DELIVERED, provider = ShipmentCarrier.UPS)
        easyPostServiceApi.enqueueResponse(GET_TRACKER, FakeEasyPostFail(status = 404, body = TRACKER_NOT_FOUND_BODY))

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        assertThat(easyPostServiceApi.responseQueue.getValue(GET_TRACKER)).hasSize(1)
        transactor.callPrimaryReadOnly { session ->
            assertThat(mostValidShipmentTracker(session, shipmentToken)?.status).isEqualTo(TrackingStatus.DELIVERED)
        }
    }

    @Test
    @RunJobs
    fun `tracker created during the run with an unknown status is still read back`() {
        easyPostServiceApi.fakeNextCreateTrackerStatus(unknown)
        val shipmentToken = createShipment("unknownStatusTrackingCode")
        easyPostServiceApi.enqueueResponse(GET_TRACKER, FakeEasyPostFail(status = 404, body = TRACKER_NOT_FOUND_BODY))

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        assertThat(easyPostServiceApi.responseQueue.getValue(GET_TRACKER)).isEmpty()
        assertThat(TestErrorAppender.removeMessagesContaining("TRACKER.NOT_FOUND")).isTrue()
    }

    @Test
    @RunJobs
    fun `skip job for unknown tracking`() {
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_UNKNOWN)

        clock.advance(24, TimeUnit.HOURS)

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.inTransitAt).isNull()
            assertThat(dbShipment.deliveredAt).isNull()
        }
    }

    @Test
    @RunJobs
    fun `dont fail on start of epoch eta`() {
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH)

        assertThat(runJob(shipmentToken).succeeded).isTrue()

        // Don't update the ETA on bad (epoch) data.
        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, shipmentToken).deliveryEtaAt).isNull()
        }
    }

    @Test
    @RunJobs
    fun `easy post tracker with delivered status updates shipment`() {
        val now = clock.currentDateTime()
        val nowPlusOneHour = now.plusHours(1)
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT)
        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.updatedAt).isEqualTo(now)
            assertThat(mostValidShipmentTracker(session, shipmentToken)?.trackedStatuses?.statuses)
                .containsExactly(TrackingStatus.UNKNOWN, TrackingStatus.PRE_TRANSIT, TrackingStatus.IN_TRANSIT)
            val inTransitAt = DateTime.parse(currentTracker().tracking_details.single { it.status == in_transit }.datetime)
            assertThat(dbShipment.inTransitAt).isEqualTo(inTransitAt)
            assertThat(dbShipment.deliveredAt).isNull()
        }

        clock.advance(1, TimeUnit.HOURS)
        easyPostServiceApi.markDelivered(FAKE_TRACKING_CODE_IN_TRANSIT)
        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.updatedAt).isEqualTo(nowPlusOneHour)
            assertThat(mostValidShipmentTracker(session, shipmentToken)?.trackedStatuses?.statuses)
                .containsExactly(
                    TrackingStatus.UNKNOWN,
                    TrackingStatus.PRE_TRANSIT,
                    TrackingStatus.IN_TRANSIT,
                    TrackingStatus.DELIVERED,
                )
            val deliveredAt = DateTime.parse(currentTracker().tracking_details.single { it.status == delivered }.datetime)
            assertThat(dbShipment.deliveredAt).isEqualTo(deliveredAt)
        }
    }

    @Test
    @RunJobs
    fun `trackers in states available for pickup, pre transit, cancelled, unknown or error don't update shipment`() {
        val now = clock.currentDateTime()
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        for (status in listOf(available_for_pickup, pre_transit, cancelled, error)) {
            easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), status))
            runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)
        }
    }

    @Test
    @RunJobs
    fun `tracker with in transit status updates shipment only if timestamp is before current in transit at timestamp`() {
        val now = clock.currentDateTime()
        val nowPlusOneHour = now.plusHours(1)
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        val inTransitAt = inTransitAt(shipmentToken)

        // updating tracker with in transit at after current in transit at value does not update shipment
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), in_transit, inTransitAt.plusHours(1)))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        // updating tracker with in transit at before current in transit at value updates shipment
        val earlierInTransitAt = inTransitAt.minusHours(1)
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), in_transit, earlierInTransitAt))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, nowPlusOneHour)
        assertThat(inTransitAt(shipmentToken)).isEqualTo(earlierInTransitAt)
    }

    @Test
    @RunJobs
    fun `tracker with failure status updates shipment only if timestamp is after current failed at timestamp`() {
        val now = clock.currentDateTime()
        val nowPlusOneHour = now.plusHours(1)
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_FAILURE)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        val failedAt = failedAt(shipmentToken)

        // updating tracker with failed at before current failed at value does not update shipment
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), failure, failedAt.minusHours(1)))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        // updating tracker with failed at after current failed at value updates shipment
        val laterFailedAt = failedAt.plusHours(1)
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), failure, laterFailedAt))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, nowPlusOneHour)
        assertThat(failedAt(shipmentToken)).isEqualTo(laterFailedAt)
    }

    @Test
    @RunJobs
    fun `tracker with return to sender status updates shipment only if timestamp is after current returned at timestamp`() {
        val now = clock.currentDateTime()
        val nowPlusOneHour = now.plusHours(1)
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_RETURN)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        val returnedAt = returnedAt(shipmentToken)

        // updating tracker with returned at before current returned at value does not update shipment
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), return_to_sender, returnedAt.minusHours(1)))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        // updating tracker with returned at after current returned at value updates shipment
        val laterReturnedAt = returnedAt.plusHours(1)
        easyPostServiceApi.replaceTracker(buildUpdatedTracker(currentTracker(), return_to_sender, laterReturnedAt))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, nowPlusOneHour)
        assertThat(returnedAt(shipmentToken)).isEqualTo(laterReturnedAt)
    }

    @Test
    @RunJobs
    fun `tracker with unchanged delivery eta should not update shipment`() {
        val now = clock.currentDateTime()
        val nowPlusOneHour = now.plusHours(1)
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        val deliveryEtaAt = deliveryEtaAt(shipmentToken)

        // unchanged delivery eta does not update shipment
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        // updating tracker with new delivery eta updates shipment
        val newDeliveryEtaAt = deliveryEtaAt.plusHours(1)
        easyPostServiceApi.replaceTracker(currentTracker().copy(est_delivery_date = newDeliveryEtaAt.toString()))
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, nowPlusOneHour)
        assertThat(deliveryEtaAt(shipmentToken)).isEqualTo(newDeliveryEtaAt)
    }

    @Test
    @RunJobs
    fun `getting the same tracker another time does not update the shipment`() {
        val now = clock.currentDateTime()
        val shipmentToken = createShipment(FAKE_TRACKING_CODE_IN_TRANSIT)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        clock.advance(1, TimeUnit.HOURS)
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)
    }

    @Test
    @RunJobs
    fun `should get new events when updating cancelled tracking code to delivered tracking code`() {
        val now = clock.currentDateTime()
        // Given - a shipment whose (distinct) tracking code resolves to a cancelled tracker.
        easyPostServiceApi.fakeNextCreateTrackerStatus(cancelled)
        val shipmentToken = createShipment("cancelledTrackingCode")
        runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken, now)

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.inTransitAt).isNull()
            assertThat(dbShipment.inTransitDetectedAt).isNull()
            assertThat(dbShipment.deliveredAt).isNull()
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.CANCELLED)
        }

        // When - the shipment's tracking code is changed to one that resolves to delivered, and the job reruns.
        transactor.callPrimary { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken)
                .updateTrackingCode(FAKE_TRACKING_CODE_DELIVERED, clock.currentDateTime())
        }
        assertThat(runJob(shipmentToken).succeeded).isTrue()

        // Then - the shipment is advanced using the new tracker.
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.inTransitAt).isNotNull()
            assertThat(dbShipment.inTransitDetectedAt).isNotNull()
            assertThat(dbShipment.deliveredAt).isNotNull()
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.DELIVERED)
        }
    }

    @Test
    @RunJobs
    fun `easy post tracker with only delivered status updates shipment`() {
        // Given - the tracker's only status is PRE_TRANSIT
        easyPostServiceApi.fakeNextCreateTrackerStatus(pre_transit)
        val shipmentToken = createShipment("preTransitOnlyTrackingCode")
        assertThat(runJob(shipmentToken).succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.PRE_TRANSIT)
            assertThat(dbShipment.inTransitAt).isNull()
            assertThat(dbShipment.inTransitDetectedAt).isNull()
            assertThat(dbShipment.deliveredAt).isNull()
        }

        // When - the tracker reports delivered (without an in_transit update first!)
        easyPostServiceApi.fakeNextCreateTrackerStatus(delivered)
        assertThat(runJob(shipmentToken).succeeded).isTrue()

        // Then - in_transit_at and delivered_at are both set, and the shipment's (brand-reported) cost is preserved.
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.DELIVERED)
            assertThat(dbShipment.inTransitAt).isNotNull()
            assertThat(dbShipment.inTransitDetectedAt).isNotNull()
            assertThat(dbShipment.deliveredAt).isNotNull()
            assertThat(dbShipment.reportedCostBrandMinor).isEqualTo(SHIPMENT_COST_CENTS)
        }
    }

    /**
     * Seeds a [DbShippingShipment] discoverable by the handler. Defaults to SHIP_ON_YOUR_OWN with a brand-reported cost
     * (mirroring the monolith order-flow shipments), which lets the shipment advance through cost finalization.
     */
    private fun createShipment(
        trackingCode: String,
        fulfillmentMethod: FulfillmentMethod = SHIP_ON_YOUR_OWN,
        provider: ShipmentCarrier? = null,
        brandProvidedCarrier: String? = null,
    ): Token<SHIPMENT> =
        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                trackingCode = trackingCode,
                provider = provider,
                brandProvidedShippingProviderName = brandProvidedCarrier,
                brandOwnerToken = Token.generate(),
                fulfillmentMethod = fulfillmentMethod,
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(SHIPMENT_COST_CENTS, USD))
            session.update(dbShipment)
            dbShipment.token
        }

    private fun runJob(shipmentToken: Token<SHIPMENT>): JobRun =
        actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(UpdateOrderShipmentJob(listOf(shipmentToken)))
        }

    private fun runUpdateOrderShipmentJobAndAssertUpdatedAt(shipmentToken: Token<SHIPMENT>, updatedAt: DateTime) {
        assertThat(runJob(shipmentToken).succeeded).isTrue()
        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, shipmentToken).updatedAt).isEqualTo(updatedAt)
        }
    }

    private fun mostValidShipmentTracker(session: ReadSession, shipmentToken: Token<SHIPMENT>): DbShipmentTracker? =
        ShipmentTrackerQueries.findMostValidByShipmentOrNull(
            session = session,
            dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
        )

    private fun currentTracker(): EasyPostTracker = easyPostServiceApi.trackers.values.single()

    private fun inTransitAt(shipmentToken: Token<SHIPMENT>): DateTime =
        transactor.callPrimaryReadOnly { ShippingShipmentQueries.findByToken(it, shipmentToken).inTransitAt!! }

    private fun failedAt(shipmentToken: Token<SHIPMENT>): DateTime =
        transactor.callPrimaryReadOnly { ShippingShipmentQueries.findByToken(it, shipmentToken).failedAt!! }

    private fun returnedAt(shipmentToken: Token<SHIPMENT>): DateTime =
        transactor.callPrimaryReadOnly { ShippingShipmentQueries.findByToken(it, shipmentToken).returnedAt!! }

    private fun deliveryEtaAt(shipmentToken: Token<SHIPMENT>): DateTime =
        transactor.callPrimaryReadOnly { ShippingShipmentQueries.findByToken(it, shipmentToken).deliveryEtaAt!! }

    private fun buildUpdatedTracker(
        tracker: EasyPostTracker,
        status: EasyPostTracker.Status,
        datetime: DateTime? = null,
    ): EasyPostTracker {
        val oldTrackingDetail = tracker.tracking_details.first()
        val newTrackingDetail = oldTrackingDetail.copy(
            status = status,
            datetime = datetime?.toString() ?: oldTrackingDetail.datetime,
        )
        return tracker.copy(
            status = status,
            tracking_details = listOf(newTrackingDetail),
        )
    }
}
