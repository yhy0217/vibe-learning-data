package com.faire.shipments

import com.faire.core.cache.FakeWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.DPDUK
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.INTERLINK_EXPRESS
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.entities.DbShippingShipmentTable
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.Duration
import org.junit.Rule
import org.junit.Test

private const val SHORT_DPD_TRACKING_CODE = "1234567890"
private const val UPDATED_TRACKING_URL = "https://example.test/updated-tracker"

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipmentTrackerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(
                DbEasyPostShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbMonolithReplicatedShipment::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingRetailerViewById::class,
                DbShippingShipment::class,
            ),
        )
        .build()

    @Inject
    private lateinit var dbShipmentTrackerFactory: DbShipmentTrackerFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    private val easyPostSampleTracker = EasyPostTracker(
        id = "test1234",
        tracking_code = "test1234",
        status = EasyPostTracker.Status.delivered,
        weight = 1.5f,
        carrier = ShipmentCarrier.FEDEX.toClientString(),
        public_url = "https://track.easypost.com/",
        tracking_details = listOf(
            EasyPostTrackingDetail(
                status = EasyPostTracker.Status.pre_transit,
                datetime = "2025-01-01T12:00:00Z",
                message = "test message",
            ),
            EasyPostTrackingDetail(
                status = EasyPostTracker.Status.in_transit,
                datetime = "2025-01-02T12:00:00Z",
                message = "test message",
            ),
        ),
    )
    private val inTransitShipmentTrackerSample = easyPostSampleTracker.toShipmentTracker()

    private val deliveredShipmentTrackerSample = easyPostSampleTracker.copy(
        tracking_details = easyPostSampleTracker.tracking_details.plusElement(
            EasyPostTrackingDetail(
                status = EasyPostTracker.Status.delivered,
                datetime = "2025-01-03T12:00:00Z",
                message = "test message",
            ),
        ),
    ).toShipmentTracker()

    @Test
    fun `Creating a DbShipmentTracker works correctly`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            val dbShipmentTracker = dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
            )
            with(dbShipmentTracker) {
                assertThat(trackingCode).isEqualTo("test1234")
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
                assertThat(vendorTrackerId).isEqualTo("12341234")
                assertThat(vendorShipmentId).isEqualTo("12341234")
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(trackingUrl).isEqualTo(inTransitShipmentTrackerSample.trackingUrl)
                assertThat(lastTrackingUpdate).isNotNull()
                assertThat(trackedStatuses?.statuses).containsExactly(
                    TrackingStatus.PRE_TRANSIT,
                    TrackingStatus.IN_TRANSIT,
                )
            }

            dbShipment.token
        }

        // Check to see if tracker persists in the DB
        transactor.callPrimaryReadOnly { session ->
            val existingTracker = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            ).single()

            with(existingTracker) {
                assertThat(trackingCode).isEqualTo("test1234")
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
                assertThat(vendorTrackerId).isEqualTo("12341234")
                assertThat(vendorShipmentId).isEqualTo("12341234")
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(trackingUrl).isEqualTo(inTransitShipmentTrackerSample.trackingUrl)
                assertThat(lastTrackingUpdate).isEqualTo(clock.currentDateTime())
                assertThat(trackedStatuses?.statuses).containsExactly(
                    TrackingStatus.PRE_TRANSIT,
                    TrackingStatus.IN_TRANSIT,
                )
            }
        }
    }

    @Test
    fun `createOrUpdate can create a shipment tracker and persist in the database`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            // Create a tracker using createOrUpdate
            val dbShipmentTracker = dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
                now = clock.currentDateTime(),
            )

            with(dbShipmentTracker) {
                assertThat(trackingCode).isEqualTo("test1234")
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
                assertThat(vendorTrackerId).isEqualTo("12341234")
                assertThat(vendorShipmentId).isEqualTo("12341234")
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(trackingUrl).isEqualTo(inTransitShipmentTrackerSample.trackingUrl)
                assertThat(lastTrackingUpdate).isEqualTo(clock.currentDateTime())
                assertThat(trackedStatuses?.statuses).containsExactly(
                    TrackingStatus.PRE_TRANSIT,
                    TrackingStatus.IN_TRANSIT,
                )
            }

            dbShipment.token
        }

        // Check to see if tracker persists in the DB
        transactor.callPrimaryReadOnly { session ->
            val existingTracker = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            ).single()

            with(existingTracker) {
                assertThat(trackingCode).isEqualTo("test1234")
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
                assertThat(vendorTrackerId).isEqualTo("12341234")
                assertThat(vendorShipmentId).isEqualTo("12341234")
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
                assertThat(trackingUrl).isEqualTo(inTransitShipmentTrackerSample.trackingUrl)
                assertThat(lastTrackingUpdate).isNotNull()
                assertThat(trackedStatuses?.statuses).containsExactly(
                    TrackingStatus.PRE_TRANSIT,
                    TrackingStatus.IN_TRANSIT,
                )
            }
        }
    }

    @Test
    fun `createOrUpdate removes duplicate shipment trackers`() {
        // given duplicate trackers for the same shipment
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            repeat(2) {
                dbShipmentTrackerFactory.create(
                    session = session,
                    trackingCode = "test1234",
                    carrier = ShipmentTrackingCarrier.UPS,
                    vendor = ShipmentTrackingVendor.EASY_POST,
                    vendorTrackerId = "12341234",
                    vendorShipmentId = "12341234",
                    status = TrackingStatus.IN_TRANSIT,
                    shipment = dbShipment,
                    trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                    shipmentTracker = inTransitShipmentTrackerSample,
                )
            }

            dbShipment.token
        }

        // performing a tracker update deletes duplicate trackers
        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)

            val dbTrackersBeforeUpdate = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            )
            assertThat(dbTrackersBeforeUpdate).hasSize(2)

            // after the update there is only 1 tracker, which has the correctly updated transit status
            dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.DELIVERED,
                shipment = dbShipment,
                trackingUrl = deliveredShipmentTrackerSample.trackingUrl,
                shipmentTracker = deliveredShipmentTrackerSample,
                now = clock.currentDateTime(),
            )
            val dbTrackersAfterUpdate = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            )
            assertThat(dbTrackersAfterUpdate).hasSize(1)
            assertThat(dbTrackersAfterUpdate.single().status).isEqualTo(TrackingStatus.DELIVERED)
        }
    }

    @Test
    fun `createOrUpdate can update a shipment tracker`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            // Create shipment tracker with PRE_TRANSIT status
            val dbShipmentTracker = dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
            )

            assertThat(dbShipmentTracker.status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(dbShipmentTracker.trackedStatuses?.statuses).containsExactly(
                TrackingStatus.PRE_TRANSIT,
                TrackingStatus.IN_TRANSIT,
            )

            dbShipment.token
        }
        transactor.callPrimary { session ->
            // Update the tracker to have DELIVERED status
            val dbShipmentTracker = dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.DELIVERED,
                shipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                trackingUrl = deliveredShipmentTrackerSample.trackingUrl,
                shipmentTracker = deliveredShipmentTrackerSample,
                now = clock.currentDateTime(),
            )

            assertThat(dbShipmentTracker.status).isEqualTo(TrackingStatus.DELIVERED)
            assertThat(dbShipmentTracker.trackedStatuses?.statuses).containsExactly(
                TrackingStatus.PRE_TRANSIT,
                TrackingStatus.IN_TRANSIT,
                TrackingStatus.DELIVERED,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipments = session.createYawnCriteria(DbShippingShipmentTable) { shipments ->
                addEq(shipments.trackingCode, "test1234")
            }.list()

            assertThat(dbShipments.map { it.token }).containsExactly(shipmentToken)
        }
    }

    @Test
    fun `updating a shipment tracker bumps its shipment version`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            dbShipment.token
        }

        val shipmentVersionBeforeTrackerUpdate = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).version
        }

        clock.advance(Duration.standardSeconds(1))

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val dbShipmentTracker = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            ).single()
            dbShipmentTracker.trackingUrl = UPDATED_TRACKING_URL
            session.update(dbShipmentTracker)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, shipmentToken).version)
                .isEqualTo(shipmentVersionBeforeTrackerUpdate + 1)
        }
    }

    @Test
    fun `a same-status tracker update bumps the shipment and refreshes its event snapshot`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            dbShipment.token
        }
        val shipmentVersionBefore = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).version
        }

        clock.advance(Duration.standardSeconds(1))

        transactor.callPrimary { session ->
            dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                trackingUrl = UPDATED_TRACKING_URL,
                shipmentTracker = inTransitShipmentTrackerSample,
                now = clock.currentDateTime(),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.version).isEqualTo(shipmentVersionBefore + 1)
            assertThat(dbShipment.getEvent(FakeWireAdapter).shipmentTracker?.trackingUrl)
                .isEqualTo(UPDATED_TRACKING_URL)
        }
    }

    @Test
    fun `creating a lower-status competing tracker bumps the shipment and keeps the most valid snapshot`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            dbShipment.token
        }
        val shipmentVersionBefore = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).version
        }

        clock.advance(Duration.standardSeconds(1))

        transactor.callPrimary { session ->
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = DPDUK,
                status = TrackingStatus.PRE_TRANSIT,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.version).isEqualTo(shipmentVersionBefore + 1)
            with(dbShipment.getEvent(FakeWireAdapter).shipmentTracker!!) {
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
            }
        }
    }

    @Test
    fun `One shipment can have several trackers with different carriers`() {
        transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            // Create two shipment trackers with different carriers
            val dpdUkTracker = createTrackerWithCarrier(session, DPDUK, dbShipment)
            val interlinkExpressTracker = createTrackerWithCarrier(session, INTERLINK_EXPRESS, dbShipment)

            assertThat(dpdUkTracker.carrier).isEqualTo(DPDUK)
            assertThat(interlinkExpressTracker.carrier).isEqualTo(INTERLINK_EXPRESS)
        }
    }

    @Test
    fun `lastTrackingUpdate is updated when status changes`() {
        val initialTime = clock.currentDateTime()

        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234", initialTime)

            val dbShipmentTracker = dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
            )

            assertThat(dbShipmentTracker.lastTrackingUpdate).isNotNull()

            dbShipment.token
        }

        clock.advance(Duration.standardHours(1))
        val laterTime = clock.currentDateTime()

        transactor.callPrimary { session ->
            // Update with a different status - lastTrackingUpdate SHOULD be updated
            val dbShipmentTracker = dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.DELIVERED,
                shipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                trackingUrl = deliveredShipmentTrackerSample.trackingUrl,
                shipmentTracker = deliveredShipmentTrackerSample,
                now = laterTime,
            )

            assertThat(dbShipmentTracker.lastTrackingUpdate).isEqualTo(laterTime)
        }
    }

    @Test
    fun `lastTrackingUpdate is NOT updated when status remains the same`() {
        val (shipmentToken, initialLastTrackingUpdate) = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            val dbShipmentTracker = dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
            )

            assertThat(dbShipmentTracker.lastTrackingUpdate).isNotNull()
            return@callPrimary dbShipment.token to dbShipmentTracker.lastTrackingUpdate!!
        }

        clock.advance(Duration.standardHours(1))

        transactor.callPrimary { session ->
            // Update with the SAME status - lastTrackingUpdate should NOT be updated
            val dbShipmentTracker = dbShipmentTrackerFactory.createOrUpdate(
                session = session,
                trackingCode = "test1234",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "12341234",
                vendorShipmentId = "12341234",
                status = TrackingStatus.IN_TRANSIT,
                shipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
                now = clock.currentDateTime(),
            )

            // lastTrackingUpdate should still be the initial time since status didn't change
            assertThat(dbShipmentTracker.lastTrackingUpdate).isEqualTo(initialLastTrackingUpdate)
        }
    }

    @Test
    fun `findMostValidByShipmentOrNull ignores soft-deleted trackers`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            // CANCELLED outranks IN_TRANSIT, so it would win if soft-deleted rows were still candidates.
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = DPDUK,
                status = TrackingStatus.CANCELLED,
                dbShipment = dbShipment,
            ).softDelete(session)

            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val mostValidTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(
                session = session,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
            )

            assertThat(mostValidTracker?.status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(mostValidTracker?.carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
        }
    }

    @Test
    fun `ShipmentEvent carries the most valid live tracker when a tracker is soft-deleted in the same session`() {
        transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")
            val inTransitTracker = createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = DPDUK,
                status = TrackingStatus.CANCELLED,
                dbShipment = dbShipment,
            ).softDelete(session)

            with(dbShipment.getEvent(FakeWireAdapter).shipmentTracker) {
                assertThat(this).isEqualTo(inTransitTracker.toReplicationEvent())
                assertThat(this).isEqualTo(
                    ShipmentTrackerQueries.findMostValidByShipmentOrNull(session, dbShipment)!!.toReplicationEvent(),
                )
            }
        }
    }

    @Test
    fun `ShipmentEvent carries no tracker when none matches the shipment tracking code`() {
        transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
                trackingCode = "some-other-code",
            )

            assertThat(dbShipment.getEvent(FakeWireAdapter).shipmentTracker).isNull()
        }
    }

    @Test
    fun `findMostValidByShipments resolves a tracker per shipment`() {
        val shipmentTokens = transactor.callPrimary { session ->
            listOf("test1234", "test5678").map { trackingCode ->
                val dbShipment = createShipment(session, trackingCode)
                createTrackerWithCarrierAndStatus(
                    session = session,
                    carrier = ShipmentTrackingCarrier.UPS,
                    status = TrackingStatus.IN_TRANSIT,
                    dbShipment = dbShipment,
                    trackingCode = trackingCode,
                )
                dbShipment.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { ShippingShipmentQueries.findByToken(session, it) }

            val mostValidTrackersByShipmentId =
                ShipmentTrackerQueries.findMostValidByShipments(session, dbShipments)

            assertThat(
                dbShipments.map { mostValidTrackersByShipmentId[it.id]?.trackingCode },
            ).containsExactly("test1234", "test5678")
        }
    }

    @Test
    fun `findMostValidByShipmentOrNull ranks by tracking status ordinal and not alphabetically`() {
        // CANCELLED sorts before IN_TRANSIT alphabetically, but its ordinal outranks IN_TRANSIT's.
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = "test1234",
            trackers = listOf(
                "test1234" to TrackingStatus.IN_TRANSIT,
                "test1234" to TrackingStatus.CANCELLED,
            ),
        )

        assertThat(mostValidTracker?.status).isEqualTo(TrackingStatus.CANCELLED)
    }

    @Test
    fun `findMostValidByShipmentOrNull prefers the earliest created tracker when statuses tie`() {
        val (shipmentToken, earliestTrackerToken) = transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "test1234")

            val earliestTracker = createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )
            clock.advance(Duration.standardHours(1))
            createTrackerWithCarrierAndStatus(
                session = session,
                carrier = DPDUK,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )

            dbShipment.token to earliestTracker.token
        }

        transactor.callPrimaryReadOnly { session ->
            val mostValidTracker = ShipmentTrackerQueries.findMostValidByShipmentOrNull(
                session = session,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
            )

            assertThat(mostValidTracker?.token).isEqualTo(earliestTrackerToken)
        }
    }

    @Test
    fun `findMostValidByShipmentOrNull matches tracking codes case insensitively`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = "abc123XYZ",
            trackers = listOf("AbC123xyz" to TrackingStatus.IN_TRANSIT),
        )

        assertThat(mostValidTracker?.trackingCode).isEqualTo("AbC123xyz")
    }

    @Test
    fun `findMostValidByShipmentOrNull matches a DPDUK tracker holding the expanded short tracking code`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = SHORT_DPD_TRACKING_CODE,
            shipmentProvider = ShipmentCarrier.DPDUK,
            trackers = listOf(SHORT_DPD_TRACKING_CODE.toFullDpdTrackingCode() to TrackingStatus.IN_TRANSIT),
        )

        assertThat(mostValidTracker?.trackingCode).isEqualTo(SHORT_DPD_TRACKING_CODE.toFullDpdTrackingCode())
    }

    @Test
    fun `findMostValidByShipmentOrNull does not expand short tracking codes for carriers other than DPDUK`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = SHORT_DPD_TRACKING_CODE,
            shipmentProvider = ShipmentCarrier.UPS,
            trackers = listOf(SHORT_DPD_TRACKING_CODE.toFullDpdTrackingCode() to TrackingStatus.IN_TRANSIT),
        )

        assertThat(mostValidTracker).isNull()
    }

    @Test
    fun `findMostValidByShipmentOrNull matches a tracker without a tracking code to a shipment without one`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = null,
            trackers = listOf(null to TrackingStatus.PRE_TRANSIT),
        )

        assertThat(mostValidTracker?.trackingCode).isNull()
        assertThat(mostValidTracker?.status).isEqualTo(TrackingStatus.PRE_TRANSIT)
    }

    @Test
    fun `findMostValidByShipmentOrNull excludes trackers for a different tracking code`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = "test1234",
            trackers = listOf(
                "some-other-code" to TrackingStatus.DELIVERED,
                "test1234" to TrackingStatus.IN_TRANSIT,
            ),
        )

        assertThat(mostValidTracker?.trackingCode).isEqualTo("test1234")
        assertThat(mostValidTracker?.status).isEqualTo(TrackingStatus.IN_TRANSIT)
    }

    @Test
    fun `findMostValidByShipmentOrNull returns null when there are no trackers`() {
        val mostValidTracker = findMostValidTrackerForShipment(
            shipmentTrackingCode = "test1234",
            trackers = listOf(),
        )

        assertThat(mostValidTracker).isNull()
    }

    /**
     * Persists a shipment with [trackers] (created in list order, each an hour apart so that `createdAt`
     * ordering is deterministic) and resolves its most valid tracker in a separate read-only transaction.
     */
    private fun findMostValidTrackerForShipment(
        shipmentTrackingCode: String?,
        shipmentProvider: ShipmentCarrier? = null,
        trackers: List<Pair<String?, TrackingStatus>>,
    ): DbShipmentTracker? {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = createShipment(
                session = session,
                trackingCode = shipmentTrackingCode,
                provider = shipmentProvider,
            )
            for ((trackerTrackingCode, status) in trackers) {
                createTrackerWithCarrierAndStatus(
                    session = session,
                    carrier = ShipmentTrackingCarrier.UPS,
                    status = status,
                    dbShipment = dbShipment,
                    trackingCode = trackerTrackingCode,
                )
                clock.advance(Duration.standardHours(1))
            }

            dbShipment.token
        }

        return transactor.callPrimaryReadOnly { session ->
            ShipmentTrackerQueries.findMostValidByShipmentOrNull(
                session = session,
                dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken),
            )
        }
    }

    @Test
    fun `queries find trackers with mixed-case tracking code`() {
        transactor.callPrimary { session ->
            val dbShipment = createShipment(session, "AbC123xyz")

            val created = dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "AbC123xyz",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "trk_mixedCase",
                vendorShipmentId = "rmShipmentId99",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
                shipmentTracker = inTransitShipmentTrackerSample,
            )

            assertThat(created.id).isNotNull()
            assertThat(created.trackingCode).isEqualTo("AbC123xyz")

            val byMixedCaseTrackingCode = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "abc123xyz",
                now = clock.currentDateTime(),
            ).single()
            assertThat(byMixedCaseTrackingCode.id).isEqualTo(created.id)

            // Vendor ids use case-sensitive equality (CRDB btree-friendly). MySQL collation may still CI-match.
            assertThat(
                ShipmentTrackerQueries.findByVendorTrackerId(session, "trk_mixedCase").single().id,
            ).isEqualTo(created.id)
            assertThat(
                ShipmentTrackerQueries.findByVendorShipmentId(session, "rmShipmentId99").single().id,
            ).isEqualTo(created.id)
        }
    }

    @Test
    fun `findShipmentTrackers with null tracking code only matches trackers without a tracking code`() {
        transactor.callPrimary { session ->
            val dbShipment = createShipment(session, trackingCode = null)
            val trackerWithoutCode = createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
                trackingCode = null,
            )
            val trackerWithCode = createTrackerWithCarrierAndStatus(
                session = session,
                carrier = ShipmentTrackingCarrier.UPS,
                status = TrackingStatus.IN_TRANSIT,
                dbShipment = dbShipment,
            )

            val byNullTrackingCode = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = null,
                now = clock.currentDateTime(),
            )
            assertThat(byNullTrackingCode.map { it.id }).containsExactly(trackerWithoutCode.id)

            val byTrackingCode = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "test1234",
                now = clock.currentDateTime(),
            )
            assertThat(byTrackingCode.map { it.id }).containsExactly(trackerWithCode.id)
        }
    }

    private fun createShipment(
        session: WriteSession,
        trackingCode: String?,
        trackingCodeUpdatedAt: DateTime = clock.currentDateTime(),
        provider: ShipmentCarrier? = null,
    ): DbShippingShipment = dbShipmentFactory.create(
        session = session,
        trackingCode = trackingCode,
        trackingCodeUpdatedAt = trackingCodeUpdatedAt,
        provider = provider,
    )

    private fun createTrackerWithCarrier(
        session: WriteSession,
        carrier: ShipmentTrackingCarrier,
        dbShipment: DbShippingShipment,
    ): DbShipmentTracker = createTrackerWithCarrierAndStatus(
        session = session,
        carrier = carrier,
        status = TrackingStatus.PRE_TRANSIT,
        dbShipment = dbShipment,
    )

    private fun createTrackerWithCarrierAndStatus(
        session: WriteSession,
        carrier: ShipmentTrackingCarrier,
        status: TrackingStatus,
        dbShipment: DbShippingShipment,
        trackingCode: String? = "test1234",
    ): DbShipmentTracker {
        return dbShipmentTrackerFactory.create(
            session = session,
            trackingCode = trackingCode,
            carrier = carrier,
            vendor = ShipmentTrackingVendor.EASY_POST,
            vendorTrackerId = "12341234",
            vendorShipmentId = "12341234",
            status = status,
            shipment = dbShipment,
            trackingUrl = inTransitShipmentTrackerSample.trackingUrl,
            shipmentTracker = inTransitShipmentTrackerSample,
        )
    }
}
