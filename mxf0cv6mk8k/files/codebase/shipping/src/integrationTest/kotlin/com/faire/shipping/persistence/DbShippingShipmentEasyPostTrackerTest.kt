package com.faire.shipping.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostTracker
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DbShippingShipmentEasyPostTrackerTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `setting easyPostTracker persists the tracker and updates easyPostTrackerId and trackingStatus`() {
        val tracker = EasyPostTracker(
            id = "trk_123",
            status = EasyPostTracker.Status.in_transit,
            tracking_code = "1Z999AA10123456784",
        )

        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session)
            dbShipment.easyPostTracker = tracker
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.easyPostTracker).isNotNull()
            assertThat(dbShipment.easyPostTracker!!.id).isEqualTo("trk_123")
            assertThat(dbShipment.easyPostTracker!!.status).isEqualTo(EasyPostTracker.Status.in_transit)
            assertThat(dbShipment.easyPostTrackerId).isEqualTo("trk_123")
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.IN_TRANSIT)
        }
    }

    @Test
    fun `clearing easyPostTracker clears easyPostTrackerId and trackingStatus`() {
        val tracker = EasyPostTracker(
            id = "trk_456",
            status = EasyPostTracker.Status.pre_transit,
        )

        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session)
            dbShipment.easyPostTracker = tracker
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.easyPostTracker).isNotNull()
            assertThat(dbShipment.easyPostTrackerId).isEqualTo("trk_456")
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.PRE_TRANSIT)
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.easyPostTracker = null
            session.update(dbShipment)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.easyPostTracker).isNull()
            assertThat(dbShipment.easyPostTrackerId).isNull()
            assertThat(dbShipment.trackingStatus).isNull()
        }
    }

    @Test
    fun `easyPostTracker setter maps all tracking statuses correctly`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        val statusMappings = mapOf(
            EasyPostTracker.Status.unknown to TrackingStatus.UNKNOWN,
            EasyPostTracker.Status.pre_transit to TrackingStatus.PRE_TRANSIT,
            EasyPostTracker.Status.in_transit to TrackingStatus.IN_TRANSIT,
            EasyPostTracker.Status.out_for_delivery to TrackingStatus.OUT_FOR_DELIVERY,
            EasyPostTracker.Status.delivered to TrackingStatus.DELIVERED,
            EasyPostTracker.Status.available_for_pickup to TrackingStatus.AVAILABLE_FOR_PICKUP,
            EasyPostTracker.Status.return_to_sender to TrackingStatus.RETURN_TO_SENDER,
            EasyPostTracker.Status.failure to TrackingStatus.FAILURE,
            EasyPostTracker.Status.cancelled to TrackingStatus.CANCELLED,
            EasyPostTracker.Status.error to TrackingStatus.ERROR,
        )

        for ((easyPostStatus, expectedTrackingStatus) in statusMappings) {
            transactor.callPrimary { session ->
                val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
                dbShipment.easyPostTracker = EasyPostTracker(
                    id = "trk_status_${easyPostStatus.name}",
                    status = easyPostStatus,
                )
                session.update(dbShipment)
            }

            transactor.callPrimaryReadOnly { session ->
                val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
                assertThat(dbShipment.trackingStatus).isEqualTo(expectedTrackingStatus)
            }
        }
    }

    @Test
    fun `updateTrackingCode sets tracking code and clears easyPostTracker`() {
        val now = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "OLDCODE123",
            )
            dbShipment.easyPostTracker = EasyPostTracker(
                id = "trk_abc123",
                status = EasyPostTracker.Status.in_transit,
            )
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isEqualTo("OLDCODE123")
            assertThat(dbShipment.easyPostTracker).isNotNull()
            assertThat(dbShipment.easyPostTrackerId).isEqualTo("trk_abc123")
            assertThat(dbShipment.trackingStatus).isEqualTo(TrackingStatus.IN_TRANSIT)

            dbShipment.updateTrackingCode("NEWCODE456", now)
            session.update(dbShipment)
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isEqualTo("NEWCODE456")
            assertThat(dbShipment.trackingCodeUpdatedAt).isEqualTo(now)
            assertThat(dbShipment.easyPostTracker).isNull()
            assertThat(dbShipment.easyPostTrackerId).isNull()
            assertThat(dbShipment.trackingStatus).isNull()
        }
    }

    @Test
    fun `updateTrackingCode with null tracking code clears tracker fields`() {
        val now = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "TRACK789",
            )
            dbShipment.easyPostTracker = EasyPostTracker(
                id = "trk_xyz789",
                status = EasyPostTracker.Status.in_transit,
            )
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            dbShipment.updateTrackingCode(null, now)
            session.update(dbShipment)
        }

        transactor.callPrimary { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isNull()
            assertThat(dbShipment.normalizedTrackingCode).isNull()
            assertThat(dbShipment.easyPostTracker).isNull()
            assertThat(dbShipment.easyPostTrackerId).isNull()
            assertThat(dbShipment.trackingStatus).isNull()
            // trackingCodeUpdatedAt is not updated when trackingCode is null (setter guard)
            assertThat(dbShipment.trackingCodeUpdatedAt).isNull()
        }
    }
}
