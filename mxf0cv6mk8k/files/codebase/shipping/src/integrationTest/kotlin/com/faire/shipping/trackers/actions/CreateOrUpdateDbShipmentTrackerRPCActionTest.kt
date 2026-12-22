package com.faire.shipping.trackers.actions

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShipmentTrackerTable
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerRequest
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CreateOrUpdateDbShipmentTrackerRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var createOrUpdateDbShipmentTrackerRPCAction: CreateOrUpdateDbShipmentTrackerRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentTrackerFactory: DbShipmentTrackerFactory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `CreateOrUpdateDbShipmentTracker creates a new tracker successfully`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        val inTransitShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.in_transit,
            weight = 1.5f,
            carrier = ShipmentCarrier.UPS.toClientString(),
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
        ).toShipmentTracker()

        val response = createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = inTransitShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        with(response.shipmentTracker!!) {
            assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
            assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
            assertThat(trackingCode).isEqualTo("123456")
            assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
            assertThat(vendorTrackerId).isEqualTo("vendor123")
            assertThat(trackingUrl).isEqualTo("https://track.easypost.com/")
        }

        // Verify the tracker was persisted
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val trackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "123456",
                now = clock.currentDateTime(),
            )
            assertThat(trackers).hasSize(1)
            with(trackers.single()) {
                assertThat(trackingCode).isEqualTo("123456")
                assertThat(carrier).isEqualTo(ShipmentTrackingCarrier.UPS)
                assertThat(vendor).isEqualTo(ShipmentTrackingVendor.EASY_POST)
                assertThat(status).isEqualTo(TrackingStatus.IN_TRANSIT)
            }
        }
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker updates an existing tracker`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        val inTransitShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.in_transit,
            weight = 1.5f,
            carrier = ShipmentCarrier.UPS.toClientString(),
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
        ).toShipmentTracker()

        // Create initial tracker
        createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = inTransitShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        val deliveredShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.delivered,
            weight = 1.5f,
            carrier = ShipmentCarrier.UPS.toClientString(),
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
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.delivered,
                    datetime = "2025-01-03T12:00:00Z",
                    message = "Package delivered",
                ),
            ),
        ).toShipmentTracker()

        // Update the tracker
        val response = createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.DELIVERED,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = deliveredShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        with(response.shipmentTracker!!) {
            assertThat(status).isEqualTo(TrackingStatus.DELIVERED)
            assertThat(trackingCode).isEqualTo("123456")
        }

        // Verify only one tracker exists with updated status
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val trackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "123456",
                now = clock.currentDateTime(),
            )
            assertThat(trackers).hasSize(1)
            assertThat(trackers.single().status).isEqualTo(TrackingStatus.DELIVERED)
        }
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker removes duplicate trackers`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        val inTransitShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.in_transit,
            weight = 1.5f,
            carrier = ShipmentCarrier.UPS.toClientString(),
            public_url = "https://track.easypost.com/",
            tracking_details = listOf(
                EasyPostTrackingDetail(
                    status = EasyPostTracker.Status.in_transit,
                    datetime = "2025-01-02T12:00:00Z",
                    message = "test message",
                ),
            ),
        ).toShipmentTracker()

        // Create two duplicate trackers by calling the action twice rapidly
        createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = inTransitShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = inTransitShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        // Call again to trigger duplicate cleanup
        createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = inTransitShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        // Verify only one tracker remains
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            val trackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "123456",
                now = clock.currentDateTime(),
            )
            assertThat(trackers).hasSize(1)
        }
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker soft-deletes duplicate trackers instead of hard-deleting them`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        // Seed two duplicate trackers directly, bypassing createOrUpdate's own dedup so the duplicate
        // is deterministic (mirrors the rare race where two trackers are created simultaneously).
        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            repeat(2) {
                dbShipmentTrackerFactory.create(
                    session = session,
                    trackingCode = "123456",
                    carrier = ShipmentTrackingCarrier.UPS,
                    vendor = ShipmentTrackingVendor.EASY_POST,
                    vendorTrackerId = "vendor123",
                    vendorShipmentId = "shipment123",
                    status = TrackingStatus.IN_TRANSIT,
                    shipment = dbShipment,
                    trackingUrl = "https://track.easypost.com/",
                    shipmentTracker = ShipmentTracker(carrier = ShipmentTrackingCarrier.UPS),
                )
            }
        }

        val deliveredShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.delivered,
            carrier = ShipmentCarrier.UPS.toClientString(),
            public_url = "https://track.easypost.com/",
            tracking_details = listOf(),
        ).toShipmentTracker()

        // Trigger createOrUpdate's dedup cleanup through the real RPC path.
        createOrUpdateDbShipmentTracker(
            CreateOrUpdateDbShipmentTrackerRequest(
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.DELIVERED,
                shipmentToken = shipmentToken.toString(),
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = deliveredShipmentTracker,
                nowMillis = clock.currentTimeMillis(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)

            val activeTrackers = ShipmentTrackerQueries.findShipmentTrackers(
                session = session,
                dbShipment = dbShipment,
                carrier = ShipmentTrackingCarrier.UPS,
                trackingCode = "123456",
                now = clock.currentDateTime(),
            )
            assertThat(activeTrackers).hasSize(1)

            // The one seeded duplicate still exists as a physical row, marked deleted, rather than
            // being hard-deleted — required for GER to replicate the deletion. createOrUpdate reuses
            // the most-recent existing tracker in place, so no third row is created here.
            val allTrackersIncludingSoftDeleted = session.createYawnCriteria(DbShipmentTrackerTable) { dbShipmentTracker ->
                val shipments = join(dbShipmentTracker.shipment)
                addEq(shipments.id, dbShipment.id)
                addEq(dbShipmentTracker.carrier, ShipmentTrackingCarrier.UPS)
            }.list()
            assertThat(allTrackersIncludingSoftDeleted).hasSize(2)
            assertThat(allTrackersIncludingSoftDeleted.count { it.isDeleted }).isEqualTo(1)
        }
    }

    @Test
    fun `hard-deleting a shipment tracker is rejected`() {
        transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipmentTrackerFactory.create(
                session = session,
                trackingCode = "123456",
                carrier = ShipmentTrackingCarrier.UPS,
                vendor = ShipmentTrackingVendor.EASY_POST,
                vendorTrackerId = "vendor123",
                vendorShipmentId = "shipment123",
                status = TrackingStatus.IN_TRANSIT,
                shipment = dbShipment,
                trackingUrl = "https://track.easypost.com/",
                shipmentTracker = ShipmentTracker(carrier = ShipmentTrackingCarrier.UPS),
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                val tracker = ShipmentTrackerQueries.findByVendorTrackerId(session, "vendor123").single()
                session.delete(tracker)
            }
        }.isIllegalStateException().hasMessageContaining("Attempting to remove a soft-deletable entity")
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker throws exception when shipmentToken is missing`() {
        val inTransitShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.in_transit,
            carrier = ShipmentCarrier.UPS.toClientString(),
            public_url = "https://track.easypost.com/",
            tracking_details = listOf(),
        ).toShipmentTracker()

        assertThatCode {
            createOrUpdateDbShipmentTracker(
                CreateOrUpdateDbShipmentTrackerRequest(
                    trackingCode = "123456",
                    carrier = ShipmentTrackingCarrier.UPS,
                    vendor = ShipmentTrackingVendor.EASY_POST,
                    shipmentTracker = inTransitShipmentTracker,
                    nowMillis = clock.currentTimeMillis(),
                ),
            )
        }.isIllegalArgumentException("Missing required fields in request")
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker throws exception when shipmentTracker is missing`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        assertThatCode {
            createOrUpdateDbShipmentTracker(
                CreateOrUpdateDbShipmentTrackerRequest(
                    trackingCode = "123456",
                    carrier = ShipmentTrackingCarrier.UPS,
                    vendor = ShipmentTrackingVendor.EASY_POST,
                    shipmentToken = shipmentToken.toString(),
                    nowMillis = clock.currentTimeMillis(),
                ),
            )
        }.isIllegalArgumentException("Missing required fields in request")
    }

    @Test
    fun `CreateOrUpdateDbShipmentTracker throws exception when nowMillis is missing`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session, trackingCode = "123456", brandOwnerToken = Token.generate())
            dbShipment.token
        }

        val inTransitShipmentTracker = EasyPostTracker(
            id = "vendor123",
            tracking_code = "123456",
            status = EasyPostTracker.Status.in_transit,
            carrier = ShipmentCarrier.UPS.toClientString(),
            public_url = "https://track.easypost.com/",
            tracking_details = listOf(),
        ).toShipmentTracker()

        assertThatCode {
            createOrUpdateDbShipmentTracker(
                CreateOrUpdateDbShipmentTrackerRequest(
                    trackingCode = "123456",
                    carrier = ShipmentTrackingCarrier.UPS,
                    vendor = ShipmentTrackingVendor.EASY_POST,
                    shipmentToken = shipmentToken.toString(),
                    shipmentTracker = inTransitShipmentTracker,
                ),
            )
        }.isIllegalArgumentException("Missing required fields in request")
    }

    private fun createOrUpdateDbShipmentTracker(
        request: CreateOrUpdateDbShipmentTrackerRequest,
    ): CreateOrUpdateDbShipmentTrackerResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            createOrUpdateDbShipmentTrackerRPCAction.CreateOrUpdateDbShipmentTracker(request)
        }
}
