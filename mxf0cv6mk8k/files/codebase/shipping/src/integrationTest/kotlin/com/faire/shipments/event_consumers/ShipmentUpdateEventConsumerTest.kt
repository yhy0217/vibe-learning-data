package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.proto.sapient.SapientWebhookEvent.Event
import com.faire.proto.sapient.SapientWebhookEvent.Location
import com.faire.proto.sapient.SapientWebhookEvent.Milestone
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.jobs.update_shipments.ShipmentTrackingUpdateJob
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.RunJobs
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJob
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJobHandler
import com.faire.vendor.sapient.jobs.SapientTrackerEventJob
import com.faire.vendor.sapient.jobs.SapientTrackerEventJobHandler
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val FAKE_ROYALMAIL_TRACKING_CODE = "TT000000005GB"
private const val FAKE_ROYALMAIL_SHIPMENT_ID = "aa24f1fd-d976-4c28-bec8-fe3d6f84ec1e"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentUpdateEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var sapientTrackerEventJobHandler: SapientTrackerEventJobHandler

    @Inject
    private lateinit var easyPostTrackerEventJobHandler: EasyPostTrackerEventJobHandler

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    @RunJobs
    fun `shipment update event is published for easypost shipment`() {
        jobResultsTracker.trackResultsFor(
            ShipmentTrackingUpdateJob::class.java,
        )

        val easyPostShipmentId = "shp_123456789"
        val easyPostTrackerEvent = createEasyPostTrackerEvent(easyPostShipmentId)
        val easyPostTracker = easyPostTrackerEvent.result!!
        val shipmentCarrier = ShipmentCarrier.fromEasyPostString(easyPostTracker.carrier)

        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                brandOwnerToken = Token.generate(),
                easyPostShipmentId = easyPostShipmentId,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                dbBrandCurrency = CurrencyUnit.USD,
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(0L, CurrencyUnit.USD))
            session.update(dbShipment)
        }
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            easyPostTrackerEventJobHandler.handle(EasyPostTrackerEventJob(easyPostTrackerEvent))
        }
        assertThat(result.succeeded).isTrue()
        // Async event is published and job is processed
        assertThat(eventBus.publishedEvents().singleOrNull { it is ShipmentTrackingUpdateEvent }).isNotNull()
        val shipmentTrackingUpdateJobResult = jobResultsTracker.getJobRunResults<ShipmentTrackingUpdateJob>()
        assertThat(shipmentTrackingUpdateJobResult.first().succeeded).isTrue()

        // Verify dbShipment is updated
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId).single()
            assertThat(dbShipment.easyPostTracker).isEqualTo(easyPostTracker)
            with(dbShipment) {
                assertThat(provider).isEqualTo(shipmentCarrier)
                assertThat(inTransitAt).isNotNull()
                assertThat(trackingStatus).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            }
        }
    }

    @Test
    @RunJobs
    fun `shipment update event is published for sapient shipment`() {
        clock.setNow(DateTime(2024, 1, 1, 0, 0))
        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                brandOwnerToken = Token.generate(),
                trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
                provider = ROYAL_MAIL,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                dbBrandCurrency = CurrencyUnit.USD,
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(0L, CurrencyUnit.USD))
            session.update(dbShipment)
        }
        val sapientTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            status = Milestone.IN_TRANSIT,
        )
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            sapientTrackerEventJobHandler.handle(SapientTrackerEventJob(sapientTrackerEvents))
        }
        assertThat(result.succeeded).isTrue()

        // Async event is published
        assertThat(eventBus.publishedEvents().singleOrNull { it is ShipmentTrackingUpdateEvent }).isNotNull()

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            ).single()
            with(dbShipment) {
                assertThat(provider).isEqualTo(ROYAL_MAIL)
                assertThat(inTransitAt).isNotNull()
                assertThat(trackingStatus).isEqualTo(Shipment.TrackingStatus.IN_TRANSIT)
            }
        }
    }

    private fun createEasyPostTrackerEvent(easyPostShipmentId: String): EasyPostTrackerEvent {
        val tracker = EasyPostTracker(
            status = EasyPostTracker.Status.in_transit,
            shipment_id = easyPostShipmentId,
            carrier = ShipmentTracker.ShipmentTrackingCarrier.UPS.toString(),
            tracking_details = listOf(
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.in_transit,
                    datetime = clock.currentDateTime().toString(),
                ),
            ),
            est_delivery_date = clock.currentDateTime().plusDays(1).toString(),
        )
        return EasyPostTrackerEvent(result = tracker, description = "tracker.updated")
    }

    private fun createSapientTrackerEvents(
        trackingCode: String? = FAKE_ROYALMAIL_TRACKING_CODE,
        shipmentId: String? = FAKE_ROYALMAIL_SHIPMENT_ID,
        status: Milestone,
        // Sapient webhook event date format: YYYY-MM-DD HH:MM:SS
        updatedAt: String? = "2024-01-01 00:00:00",
    ): List<SapientWebhookEvent> {
        val sapientWebhookEvent = SapientWebhookEvent(
            trackingNumber = trackingCode,
            shipmentId = shipmentId,
            carrierCode = "RM",
            milestone = status,
            events = listOf(
                Event(
                    eventType = Event.Type.TRACKING,
                    eventDescription = "Shipment Departed Depot",
                    eventDateTime = updatedAt,
                    eventLocation = Location(
                        location = "Heathrow",
                        countryCode = "GB",
                    ),
                ),
            ),
        )

        return listOf(sapientWebhookEvent)
    }
}
