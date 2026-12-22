package com.faire.vendor.easypost.jobs

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.proto.data.ShipmentState
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipments.FetchShipmentDataEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentDutiesDetectedEvent
import com.faire.shipments.jobs.isFulfilledByBrand
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTrackingCarrier
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FAKE_TRACKING_CODE_UNKNOWN
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SHIPMENT_COST_CENTS = 10_00L

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class EasyPostTrackerEventJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var easyPostTrackerEventJobHandler: EasyPostTrackerEventJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentTrackerFactory: DbShipmentTrackerFactory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setUp() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        Logger.filterLogLevel = LogLevel.WARN
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = LogLevel.ERROR
    }

    @Test
    @RunJobs
    fun `updates the tracking status of SWF shipments`() {
        // Given
        val easyPostShipmentId = "shp_123456789" // Only SWF shipments have EasyPost Shipment IDs
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            carrier = ShipmentTrackingCarrier.UPS,
        )
        val easyPostTracker = easyPostTrackerEvent.result!!

        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        // When
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        assertThat(eventBus.listPublishedEvents<FetchShipmentDataEvent>()).isEmpty()

        // Then
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.UPS)
            assertThat(dbShipment.inTransitAt).isNotNull()

            val dbShipmentTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)
            with(dbShipmentTracker!!) {
                assertThat(carrier).isEqualTo(easyPostTracker.toShipmentTrackingCarrier())
                assertThat(status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            }
        }
    }

    @Test
    @RunJobs
    fun `updates the tracking status of SOYO shipments`() {
        // Given
        val easyPostTrackerId = "trk_123456789"
        val easyPostTrackerEvent = easyPostTrackerEvent(easyPostTrackerId = easyPostTrackerId)
        val easyPostTracker = easyPostTrackerEvent.result!!

        createShipmentWithTracker(easyPostTracker)

        // When
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        // A FetchShipmentDataEvent is emitted for the updated shipment tokens on the SOYO path.
        val updatedShipmentToken = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTracker.id!!).single().token
        }
        assertThat(eventBus.listPublishedEvents<FetchShipmentDataEvent>().single().shipmentTokens)
            .containsExactly(updatedShipmentToken)

        // Then
        transactor.callPrimaryReadOnly { session ->
            val shipmentCarrier = ShipmentCarrier.fromEasyPostString(easyPostTracker.carrier)
            val dbShipment = ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTracker.id!!).single()
            assertThat(dbShipment.provider).isEqualTo(shipmentCarrier)
            assertThat(dbShipment.inTransitAt).isNotNull()

            val dbShipmentTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)
            with(dbShipmentTracker!!) {
                assertThat(carrier).isEqualTo(easyPostTracker.toShipmentTrackingCarrier())
                assertThat(status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            }
        }
    }

    @Test
    @RunJobs
    fun `keeps the brand selected DPD provider when the Interlink Express retry tracker reports`() {
        val easyPostTrackerId = "trk_interlink_retry"
        val trackingCode = "01866813770057"
        val interlinkTrackerEvent = easyPostTrackerEvent(
            easyPostTrackerId = easyPostTrackerId,
            trackingCode = trackingCode,
        ).let { event ->
            event.copy(result = event.result!!.copy(carrier = ShipmentCarrier.INTERLINK_EXPRESS.easyPostName))
        }
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                easyPostTracker = interlinkTrackerEvent.result,
                trackingCode = trackingCode,
                provider = ShipmentCarrier.DPD,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                brandOwnerToken = Token.generate(),
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(SHIPMENT_COST_CENTS, USD))
            session.update(dbShipment)
            dbShipment.token
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(interlinkTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTrackerId).single()
            assertThat(dbShipment.token).isEqualTo(shipmentToken)
            assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.DPD)
            assertThat(dbShipment.inTransitAt).isNotNull()
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)

            val dbShipmentTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)!!
            assertThat(dbShipmentTracker.carrier).isEqualTo(ShipmentTrackingCarrier.INTERLINK_EXPRESS)
            assertThat(dbShipmentTracker.status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
        }
    }

    @Test
    @RunJobs
    fun `publishes a ShipmentDutiesDetectedEvent on every tracking update`() {
        val easyPostShipmentId = "shp_duties_123456789"
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
        )

        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        assertThat(eventBus.listPublishedEvents<ShipmentDutiesDetectedEvent>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `updates the tracking status to in_transit even when inTransitAt is already filled`() {
        // Given
        val easyPostShipmentId = "shp_in_transit_edge"
        // Sometimes the first tracker carries an `in_transit` detail while its status is still
        // `pre_transit`; that fills inTransitAt without advancing the tracking status. The follow-up
        // in_transit event must still advance the status.
        val preTransitEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            status = EasyPostTracker.Status.pre_transit,
            trackingDetails = listOf(
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.pre_transit,
                    datetime = clock.currentDateTime().toString(),
                ),
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.in_transit,
                    datetime = clock.currentDateTime().toString(),
                ),
            ),
        )
        val inTransitEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            status = EasyPostTracker.Status.in_transit,
        )

        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        // When
        actionScopedRequestInformationProvider.enteringActionScope {
            assertThat(easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(preTransitEvent)).succeeded).isTrue()
            assertThat(easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(inTransitEvent)).succeeded).isTrue()
        }

        // Then
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.inTransitAt).isNotNull()
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            assertThat(ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)!!.status)
                .isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
        }
    }

    @Test
    @RunJobs
    fun `emits a FetchShipmentDataEvent when the shipment is only found via its tracker row`() {
        // Given
        val easyPostTrackerId = "trk_fallback_123"
        val trackingCode = "fallback-tracking-code"
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostTrackerId = easyPostTrackerId,
            trackingCode = trackingCode,
        )

        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                trackingCode = trackingCode,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                brandOwnerToken = Token.generate(),
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(SHIPMENT_COST_CENTS, USD))
            session.update(dbShipment)
            dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = trackingCode,
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = easyPostTrackerId,
                vendorShipmentId = null,
                status = Shipment.TrackingStatus.PRE_TRANSIT,
                shipment = dbShipment,
                trackingUrl = null,
                shipmentTracker = ShipmentTracker(),
            )
            dbShipment.token
        }

        // When
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        // Then
        assertThat(eventBus.listPublishedEvents<FetchShipmentDataEvent>().single().shipmentTokens)
            .containsExactly(shipmentToken)
        transactor.callPrimaryReadOnly { session ->
            val dbShipmentTracker = ShipmentTrackerQueries.findByVendorTrackerId(session, easyPostTrackerId).single()
            assertThat(dbShipmentTracker.status).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
        }
    }

    @Test
    @RunJobs
    fun `should not update the shipment's est_delivery_date if tracker has an invalid eta date`() {
        // Given
        val easyPostTrackerId = "trk_123456789"
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostTrackerId = easyPostTrackerId,
            estDeliveryDate = DateTime(1900, 1, 1, 0, 0, 0).toString(),
        )
        val easyPostTracker = easyPostTrackerEvent.result!!

        createShipmentWithTracker(easyPostTracker)

        // When
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()

        // Then
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTracker.id!!).single()
            assertThat(dbShipment.deliveryEtaAt).isNull()
        }
    }

    @Test
    @RunJobs
    fun `if inTransit date is in the future set inTransit to now and log an warning`() {
        clock.setNow(DateTime(2024, 1, 1, 0, 0))

        val easyPostShipmentId = "shp_123456789"

        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        val tracker = EasyPostTracker(
            status = EasyPostTracker.Status.in_transit,
            shipment_id = easyPostShipmentId,
            carrier = ShipmentTrackingCarrier.UPS.toString(),
            tracking_details = listOf(
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.in_transit,
                    // future date time
                    datetime = clock.currentDateTime().plusHours(1).toString(),
                ),
            ),
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(
                EasyPostTrackerEventJob(
                    EasyPostTrackerEvent(result = tracker, description = "tracker.updated"),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.inTransitAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
        }

        assertThat(TestWarningAppender.takeLastMessagesContaining("Future in_transit date")).hasSize(1)

        clock.advance(1, TimeUnit.DAYS)
        val tracker2 = EasyPostTracker(
            status = EasyPostTracker.Status.delivered,
            shipment_id = easyPostShipmentId,
            carrier = ShipmentTrackingCarrier.UPS.toString(),
            tracking_details = listOf(
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.delivered,
                    // future date time
                    datetime = clock.currentDateTime().plusHours(1).toString(),
                ),
            ),
        )
        actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(
                EasyPostTrackerEventJob(
                    EasyPostTrackerEvent(result = tracker2, description = "tracker.updated"),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.deliveredAt).isEqualTo(DateTime(2024, 1, 2, 0, 0))
        }

        assertThat(TestWarningAppender.takeLastMessagesContaining("Future delivered date")).hasSize(1)
    }

    @Test
    @RunJobs
    fun `updates the tracking status of multiple shipments with the same easy post shipment id`() {
        val easyPostShipmentId = "shp_123456789"
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            carrier = ShipmentTrackingCarrier.UPS,
        )
        val easyPostTracker = easyPostTrackerEvent.result!!
        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)
        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }

        assertThat(result.succeeded).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId)
            for (dbShipment in dbShipments) {
                assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.UPS)
                assertThat(dbShipment.deliveryEtaAt).isNotNull()
                assertThat(dbShipment.trackingStatus).isEqualTo(easyPostTracker.toShipmentTracker().status)
            }
        }
    }

    @Test
    @RunJobs
    fun `does not transition shipment from DELIVERED back to IN_TRANSIT on late tracking webhook`() {
        val easyPostShipmentId = "shp_123456789"
        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)

        // relevant events for shipment in transit and delivery
        val deliveredTime = clock.currentDateTime()
        val deliveredDetails = EasyPostTrackingDetail(status = EasyPostTracker.Status.delivered, datetime = deliveredTime.toString())

        val inTransitTime = deliveredTime.minusDays(1)
        val inTransitDetails = EasyPostTrackingDetail(status = EasyPostTracker.Status.in_transit, datetime = inTransitTime.toString())

        // First, process a delivered tracker event to move shipment to DELIVERED
        val deliveredEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            status = EasyPostTracker.Status.delivered,
            trackingDetails = listOf(inTransitDetails, deliveredDetails),
        )
        val deliveredResult = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(deliveredEvent))
        }
        assertThat(deliveredResult.succeeded).isTrue()

        // shipment transit and delivery is set to the time we received the webhook
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.inTransitAt).isEqualTo(inTransitTime)
            assertThat(dbShipment.deliveredAt).isEqualTo(deliveredTime)
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.DELIVERED)
        }

        // Now, process a late in_transit tracker event — should NOT change shipment state back
        val inTransitEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            status = EasyPostTracker.Status.in_transit,
            trackingDetails = listOf(inTransitDetails),
        )
        val inTransitResult = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(inTransitEvent))
        }
        assertThat(inTransitResult.succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.inTransitAt).isEqualTo(inTransitTime)
            assertThat(dbShipment.deliveredAt).isEqualTo(deliveredTime)
            assertThat(dbShipment.state).isEqualTo(ShipmentState.State.DELIVERED)
        }
    }

    @Test
    @RunJobs
    fun `marks the shipment as delivered when tracker without tracking details is handled`() {
        val easyPostShipmentId = "shp_123456789"
        createSwfShipment(easyPostShipmentId, FAKE_TRACKING_CODE_UNKNOWN)
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = FAKE_TRACKING_CODE_UNKNOWN,
            status = EasyPostTracker.Status.delivered,
        )
        val trackerWithoutDetails = easyPostTrackerEvent.copy(
            result = easyPostTrackerEvent.result!!.copy(tracking_details = listOf()),
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(trackerWithoutDetails))
        }

        assertThat(result.succeeded).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.DELIVERED)
        }
    }

    @Test
    @RunJobs
    fun `marks the shipment as delivered when tracking code casing does not match`() {
        val easyPostShipmentId = "shp_123456789"
        createSwfShipment(easyPostShipmentId, "lowerCaseCode")
        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostShipmentId = easyPostShipmentId,
            trackingCode = "lowerCaseCode".uppercase(),
            status = EasyPostTracker.Status.delivered,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.trackingStatus).isNull()
        }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }

        assertThat(result.succeeded).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.DELIVERED)
        }
    }

    @Test
    @RunJobs
    fun `marks a third party billing shipment as delivered when tracker delivered is handled`() {
        val easyPostTrackerId = "trk_123456789"
        val trackingCode = "trk_3pb_tracking_code"
        val inTransitTracker = easyPostTrackerEvent(
            easyPostTrackerId = easyPostTrackerId,
            trackingCode = trackingCode,
        ).result!!
        createShipmentWithTracker(
            inTransitTracker,
            fulfillmentMethod = THIRD_PARTY_BILLING,
            trackingCode = trackingCode,
        )

        val easyPostTrackerEvent = easyPostTrackerEvent(
            easyPostTrackerId = easyPostTrackerId,
            trackingCode = trackingCode,
            status = EasyPostTracker.Status.delivered,
        )

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }

        assertThat(result.succeeded).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostTrackerId(session, easyPostTrackerId).single()
            assertThat(dbShipment.trackingStatus).isEqualTo(Shipment.TrackingStatus.DELIVERED)
        }
    }

    private fun easyPostTrackerEvent(
        easyPostShipmentId: String? = null,
        easyPostTrackerId: String? = null,
        trackingCode: String? = null,
        carrier: ShipmentTrackingCarrier = ShipmentTrackingCarrier.UPS,
        status: EasyPostTracker.Status = EasyPostTracker.Status.in_transit,
        estDeliveryDate: String? = clock.currentDateTime().plusDays(2).toString(),
        trackingDetails: List<EasyPostTrackingDetail> = listOf(
            EasyPostTrackingDetail(status = status, datetime = clock.currentDateTime().toString()),
        ),
    ): EasyPostTrackerEvent = EasyPostTrackerEvent(
        description = "tracker.updated",
        result = EasyPostTracker(
            id = easyPostTrackerId,
            shipment_id = easyPostShipmentId,
            tracking_code = trackingCode,
            status = status,
            carrier = carrier.toString(),
            tracking_details = trackingDetails,
            est_delivery_date = estDeliveryDate,
        ),
    )

    private fun createSwfShipment(easyPostShipmentId: String, trackingCode: String) {
        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                easyPostShipmentId = easyPostShipmentId,
                trackingCode = trackingCode,
                provider = ShipmentCarrier.UPS,
                isShipWithFaire = true,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                brandOwnerToken = Token.generate(),
            )
            dbShipment.setFaireCost(moneyOf(0L, USD), moneyOf(0L, USD))
            session.update(dbShipment)
        }
    }

    private fun createShipmentWithTracker(
        easyPostTracker: EasyPostTracker,
        fulfillmentMethod: Shipment.FulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
        trackingCode: String? = null,
    ) {
        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                easyPostTracker = easyPostTracker,
                trackingCode = trackingCode,
                fulfillmentMethod = fulfillmentMethod,
                brandOwnerToken = Token.generate(),
            )
            if (fulfillmentMethod.isFulfilledByBrand()) {
                dbShipment.setCost(reportedBrandCost = moneyOf(SHIPMENT_COST_CENTS, USD))
            }
            session.update(dbShipment)
        }
    }
}
