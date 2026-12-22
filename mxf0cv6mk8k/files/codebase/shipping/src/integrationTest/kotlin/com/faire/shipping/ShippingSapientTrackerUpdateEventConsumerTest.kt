package com.faire.shipping

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.TrackingStatus.IN_TRANSIT
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.proto.sapient.SapientWebhookEvent.Event
import com.faire.proto.sapient.SapientWebhookEvent.Location
import com.faire.proto.sapient.SapientWebhookEvent.Milestone
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.ShippingSapientTrackerUpdateEvent
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val FAKE_ROYALMAIL_TRACKING_CODE = "TT000000005GB"
private const val FAKE_ROYALMAIL_SHIPMENT_ID = "aa24f1fd-d976-4c28-bec8-fe3d6f84ec1e"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShippingSapientTrackerUpdateEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    @RunJobs
    fun `ShippingSapientTrackerUpdateEvent is handled properly`() {
        val sapientTrackerUpdateEvent = ShippingSapientTrackerUpdateEvent(
            sapientWebhookBody = listOf(
                SapientWebhookEvent(
                    trackingNumber = FAKE_ROYALMAIL_TRACKING_CODE,
                    shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
                    carrierCode = "RM",
                    milestone = Milestone.IN_TRANSIT,
                    events = listOf(
                        Event(
                            eventId = "testId",
                            eventType = Event.Type.TRACKING,
                            eventDescription = "Shipment Departed Depot",
                            eventDateTime = "2024-01-01 00:00:00",
                            eventLocation = Location(
                                location = "Heathrow",
                                countryCode = "GB",
                            ),
                        ),
                    ),
                ),
            ),
        )

        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
                brandOwnerToken = Token.generate(),
                provider = ROYAL_MAIL,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
            )
            dbShipment.setCost(reportedBrandCost = moneyOf(0L, USD))
            session.update(dbShipment)
        }

        eventBus.simulatePublish(sapientTrackerUpdateEvent)

        // Verify event is being published
        assertThat(eventBus.publishedEvents().singleOrNull { it is ShippingSapientTrackerUpdateEvent }).isNotNull()

        val now = clock.currentDateTime()
        // Shipment and ShipmentTracker is updated correctly
        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            ).single()
            assertThat(dbShipment.inTransitAt).isNotNull()

            with(ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)!!) {
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.ROYAL_MAIL)
                assertThat(status).isEqualTo(IN_TRANSIT)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.SAPIENT)
                assertThat(vendorShipmentId).isEqualTo(FAKE_ROYALMAIL_SHIPMENT_ID)
            }
        }
    }
}
