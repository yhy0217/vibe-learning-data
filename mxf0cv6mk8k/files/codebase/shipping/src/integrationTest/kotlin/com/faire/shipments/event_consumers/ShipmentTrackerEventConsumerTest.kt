package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.shipments.ShipmentTrackerEvent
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
internal class ShipmentTrackerEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject private lateinit var consumer: ShipmentTrackerEventConsumer
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var dbShipmentFactory: DbShippingShipment.Factory
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `writes when event status is newer`() {
        val shipmentToken = createShipmentWithTrackingStatus(TrackingStatus.UNKNOWN)

        consumeBatch(listOf(eventFor(shipmentToken, TrackingStatus.IN_TRANSIT)))

        assertThat(currentTrackingStatus(shipmentToken)).isEqualTo(TrackingStatus.IN_TRANSIT)
    }

    @Test
    fun `does not downgrade when event status is older`() {
        val shipmentToken = createShipmentWithTrackingStatus(TrackingStatus.DELIVERED)

        consumeBatch(listOf(eventFor(shipmentToken, TrackingStatus.IN_TRANSIT)))

        assertThat(currentTrackingStatus(shipmentToken)).isEqualTo(TrackingStatus.DELIVERED)
    }

    private fun consumeBatch(events: List<ShipmentTrackerEvent>) {
        actionScopedRequestInformationProvider.enteringActionScope {
            consumer.consumeBatch(events)
        }
    }

    private fun createShipmentWithTrackingStatus(status: TrackingStatus): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(session, brandOwnerToken = Token.generate())
            shipment.trackingStatus = status
            session.update(shipment)
            shipment.token
        }
    }

    private fun currentTrackingStatus(shipmentToken: Token<SHIPMENT>): TrackingStatus? {
        return transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).trackingStatus
        }
    }

    private fun eventFor(shipmentToken: Token<SHIPMENT>, status: TrackingStatus): ShipmentTrackerEvent {
        return ShipmentTrackerEvent(
            token = shipmentToken,
            version = 1,
            trackingStatus = status,
        )
    }
}
