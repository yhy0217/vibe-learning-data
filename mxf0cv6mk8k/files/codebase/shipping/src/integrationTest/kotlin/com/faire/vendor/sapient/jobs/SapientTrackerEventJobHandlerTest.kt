package com.faire.vendor.sapient.jobs

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.data.ShipmentState
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.proto.sapient.SapientWebhookEvent.Event
import com.faire.proto.sapient.SapientWebhookEvent.Location
import com.faire.proto.sapient.SapientWebhookEvent.Milestone
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipments.shipment_tracking.ThirdPartyShipmentTrackingResolver.carrierToThirdPartyTrackingUrlMap
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToCreate
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Fake Royal Mail tracking code provided by Intersoft Sapient.
 * https://api.intersoftsapient.net/docs/v4/api/index.html#tag/Trackings/paths/~1v4~1trackings/post
 */
private const val FAKE_ROYALMAIL_TRACKING_CODE = "TT000000005GB"
private const val FAKE_ROYALMAIL_SHIPMENT_ID = "aa24f1fd-d976-4c28-bec8-fe3d6f84ec1e"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class SapientTrackerEventJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var sapientTrackerEventJobHandler: SapientTrackerEventJobHandler

    @Inject
    private lateinit var dbShipmentFactory: DbShipmentFactory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2024, 1, 1, 0, 0))
    }

    @Test
    @RunJobs
    fun `updates the tracking status of Royal Mail shipment`() {
        createRoyalMailShipmentByTrackingCode(FAKE_ROYALMAIL_TRACKING_CODE)

        val sapientTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            status = Milestone.IN_TRANSIT,
        )

        val result = handle(SapientTrackerEventJob(sapientTrackerEvents))

        assertThat(result.succeeded).isTrue()

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            ).single()
            with(dbShipment) {
                assertThat(provider).isEqualTo(ROYAL_MAIL)
                assertThat(inTransitAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
                assertThat(trackingStatus).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
            }

            // Verify that DbShipmentTracker is updated.
            with(ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)!!) {
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.ROYAL_MAIL)
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.SAPIENT)
                assertThat(vendorShipmentId).isEqualTo(FAKE_ROYALMAIL_SHIPMENT_ID)
                assertThat(trackingUrl)
                    .isEqualTo(carrierToThirdPartyTrackingUrlMap[ShipmentTrackingCarrier.ROYAL_MAIL])
            }
        }
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `if inTransit date is in the future set inTransit to now and log a warning`() {
        clock.setNow(DateTime(2024, 1, 2, 0, 0))

        createRoyalMailShipmentByTrackingCode(FAKE_ROYALMAIL_TRACKING_CODE)

        val inTransitTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            // Current date time is 2024-01-02 00:00:00, this is a past date.
            updatedAt = "2024-01-01 00:00:00",
            status = Milestone.IN_TRANSIT,
        )

        val inTransitResult = handle(
            SapientTrackerEventJob(
                inTransitTrackerEvents,
            ),
        )

        assertThat(inTransitResult.succeeded).isTrue()

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            )
            with(dbShipments.single()) {
                assertThat(provider).isEqualTo(ROYAL_MAIL)
                assertThat(inTransitAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
                assertThat(trackingStatus).isEqualTo(TrackingStatus.IN_TRANSIT)
            }
        }

        assertThat(TestWarningAppender.takeLastMessagesContaining("Future IN_TRANSIT date")).isEmpty()

        val deliveredTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            // Future date time.
            updatedAt = "2024-01-03 00:00:00",
            status = Milestone.DELIVERED,
        )

        val deliveredResult = handle(
            SapientTrackerEventJob(
                deliveredTrackerEvents,
            ),
        )

        assertThat(deliveredResult.succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            )
            with(dbShipments.single()) {
                assertThat(provider).isEqualTo(ROYAL_MAIL)
                assertThat(inTransitAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
                assertThat(deliveredAt).isEqualTo(DateTime(2024, 1, 2, 0, 0))
                assertThat(trackingStatus).isEqualTo(TrackingStatus.DELIVERED)
                assertThat(state).isEqualTo(ShipmentState.State.DELIVERED)
            }
        }

        // Should expect 2 warnings, one for checking whether shipment should be updated and another for updating it.
        assertThat(TestWarningAppender.takeLastMessagesContaining("Future DELIVERED date")).hasSize(2)
    }

    @Test
    @RunJobs
    fun `updates the tracking status of multiple shipments with the same tracking codes`() {
        val sapientTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            status = Milestone.IN_TRANSIT,
        )
        createRoyalMailShipmentByTrackingCode(FAKE_ROYALMAIL_TRACKING_CODE)
        createRoyalMailShipmentByTrackingCode(FAKE_ROYALMAIL_TRACKING_CODE)

        val result = handle(SapientTrackerEventJob(sapientTrackerEvents))

        assertThat(result.succeeded).isTrue()

        val now = clock.currentDateTime()
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findRoyalmailShipmentsByTrackingCodes(
                session = session,
                trackingCodes = listOf(FAKE_ROYALMAIL_TRACKING_CODE),
                now = now,
            )

            assertThat(dbShipments).hasSize(2)

            for (dbShipment in dbShipments) {
                with(dbShipment) {
                    assertThat(provider).isEqualTo(ROYAL_MAIL)
                    assertThat(inTransitAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
                    assertThat(trackingStatus).isEqualTo(TrackingStatus.IN_TRANSIT)
                    assertThat(state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
                }
            }
        }
    }

    @Test
    @RunJobs
    fun `marks shipment as delivered when tracker delivered is handled`() {
        val shipmentToken = createRoyalMailShipmentByTrackingCode(FAKE_ROYALMAIL_TRACKING_CODE)
        val sapientTrackerEvents = createSapientTrackerEvents(
            trackingCode = FAKE_ROYALMAIL_TRACKING_CODE,
            shipmentId = FAKE_ROYALMAIL_SHIPMENT_ID,
            status = Milestone.DELIVERED,
        )

        val result = handle(SapientTrackerEventJob(sapientTrackerEvents))

        assertThat(result.succeeded).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)

            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.DELIVERED)
            assertThat(dbShipment.deliveredAt).isEqualTo(DateTime(2024, 1, 1, 0, 0))
            assertThat(dbShipment.state).isEqualTo(ShipmentState.State.DELIVERED)
        }
    }

    private fun handle(job: SapientTrackerEventJob): JobRun {
        return actionScopedRequestInformationProvider.enteringActionScope {
            sapientTrackerEventJobHandler.handle(job)
        }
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

    private fun createRoyalMailShipmentByTrackingCode(
        trackingCode: String? = FAKE_ROYALMAIL_TRACKING_CODE,
    ): Token<TokenType.SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.createShipments(
                session = session,
                request = CreateShipmentsRpcRequest(
                    brandOwnerToken = Token.generate<TokenType.BRAND>().id,
                    brandCurrency = "USD",
                    retailerCurrency = "USD",
                    destinationAddressToken = Token.generate<TokenType.ADDRESS>().id,
                    shipments = listOf(
                        ShipmentToCreate(
                            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                            provider = ROYAL_MAIL.easyPostName,
                            trackingCode = trackingCode,
                            brandPrice = FaireMoney(amountCents = 10_00L, currency = "USD"),
                        ),
                    ),
                ),
            ).single().token
        }
    }
}
