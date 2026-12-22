package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.event.TestEventsModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.client.createOutboundShipment
import com.faire.shipping.proto.AdvanceShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToAdvance
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class FakeShippingRPCServiceApisAdvanceShipmentsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
            install(TestEventsModule())
            install(TestTracerModule)
            install(FakeEnvModule)
            install(CommonGsonAdaptersModule)
            install(FakeShippingClientTestModule)
            install(FakeSettings.createModule(definitions = setOf(ShipWithFaireSetting)))
            bind<Transactor>().toInstance(FakeTransactor)
        }
    }

    @Inject
    private lateinit var shippingRPCServiceApisAdvanceShipmentsBlockingServer:
        FakeShippingRPCServiceApisAdvanceShipmentsBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `AdvanceShipments emits one ShipmentEvent per shipment in input order`() {
        val firstToken = Token.generate<SHIPMENT>()
        val secondToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = firstToken)
        serviceEventFixture.createOutboundShipment(shipmentToken = secondToken)
        eventBus.clearEvents<ShipmentEvent>()

        val inTransitMillis = 1_700_000_000_000L
        val deliveredMillis = 1_700_000_500_000L
        val response = shippingRPCServiceApisAdvanceShipmentsBlockingServer.AdvanceShipments(
            AdvanceShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToAdvance(
                        shipmentToken = firstToken.id,
                        targetState = ShipmentState.State.IN_TRANSIT,
                        timestampMillis = inTransitMillis,
                    ),
                    ShipmentToAdvance(
                        shipmentToken = secondToken.id,
                        targetState = ShipmentState.State.DELIVERED,
                        timestampMillis = deliveredMillis,
                    ),
                ),
            ),
        )

        val events = eventBus.takeEvents<ShipmentEvent>()
        assertThat(events.map { it.token }).containsExactly(firstToken, secondToken)
        // SOYO / non-carrier-data: IN_TRANSIT also finalizes costs.
        assertThat(events[0].state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(events[0].inTransitAt?.millis).isEqualTo(inTransitMillis)
        assertThat(events[1].state).isEqualTo(ShipmentState.State.DELIVERED)
        assertThat(events[1].deliveredAt?.millis).isEqualTo(deliveredMillis)
        assertThat(response.shipmentEvents.map { it.token })
            .containsExactlyElementsOf(events.map { it.token.id })
    }

    @Test
    fun `AdvanceShipments keeps carrier-data shipments in transit until costs are explicitly finalized`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = token,
            state = ShipmentState.State.NEW,
            fulfillmentMethod = Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT,
        )
        eventBus.clearEvents<ShipmentEvent>()

        val inTransitMillis = 1_700_000_000_000L
        shippingRPCServiceApisAdvanceShipmentsBlockingServer.AdvanceShipments(
            AdvanceShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToAdvance(
                        shipmentToken = token.id,
                        targetState = ShipmentState.State.IN_TRANSIT,
                        timestampMillis = inTransitMillis,
                    ),
                ),
            ),
        )

        // Incidental finalization on in-transit is skipped while waiting on carrier data.
        assertThat(eventBus.takeEvents<ShipmentEvent>().single().state)
            .isEqualTo(ShipmentState.State.IN_TRANSIT)

        shippingRPCServiceApisAdvanceShipmentsBlockingServer.AdvanceShipments(
            AdvanceShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToAdvance(
                        shipmentToken = token.id,
                        targetState = ShipmentState.State.SHIPMENT_COSTS_FINALIZED,
                    ),
                ),
            ),
        )

        // Explicit SHIPMENT_COSTS_FINALIZED does finalize waiting-on-carrier-data shipments.
        assertThat(eventBus.takeEvents<ShipmentEvent>().single().state)
            .isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
    }

    @Test
    fun `AdvanceShipments moves a shipment to DELIVERED and backfills inTransitAt`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = token, state = ShipmentState.State.NEW)
        eventBus.clearEvents<ShipmentEvent>()

        val deliveredMillis = 1_700_000_500_000L
        shippingRPCServiceApisAdvanceShipmentsBlockingServer.AdvanceShipments(
            AdvanceShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToAdvance(
                        shipmentToken = token.id,
                        targetState = ShipmentState.State.DELIVERED,
                        timestampMillis = deliveredMillis,
                    ),
                ),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.state).isEqualTo(ShipmentState.State.DELIVERED)
        assertThat(event.deliveredAt?.millis).isEqualTo(deliveredMillis)
        assertThat(event.inTransitAt?.millis).isEqualTo(deliveredMillis)
    }

    @Test
    fun `AdvanceShipments publishes once per shipment when folding IN_TRANSIT then DELIVERED`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = token, state = ShipmentState.State.NEW)
        eventBus.clearEvents<ShipmentEvent>()

        val inTransitMillis = 1_700_000_000_000L
        val deliveredMillis = 1_700_000_500_000L
        val response = shippingRPCServiceApisAdvanceShipmentsBlockingServer.AdvanceShipments(
            AdvanceShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToAdvance(
                        shipmentToken = token.id,
                        targetState = ShipmentState.State.IN_TRANSIT,
                        timestampMillis = inTransitMillis,
                    ),
                    ShipmentToAdvance(
                        shipmentToken = token.id,
                        targetState = ShipmentState.State.DELIVERED,
                        timestampMillis = deliveredMillis,
                    ),
                ),
            ),
        )

        val published = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(published.state).isEqualTo(ShipmentState.State.DELIVERED)
        assertThat(published.inTransitAt?.millis).isEqualTo(inTransitMillis)
        assertThat(published.deliveredAt?.millis).isEqualTo(deliveredMillis)
        assertThat(response.shipmentEvents.map { it.token }).containsExactly(token.id, token.id)
        assertThat(response.shipmentEvents.map { it.state }).containsOnly(ShipmentState.State.DELIVERED)
    }
}
