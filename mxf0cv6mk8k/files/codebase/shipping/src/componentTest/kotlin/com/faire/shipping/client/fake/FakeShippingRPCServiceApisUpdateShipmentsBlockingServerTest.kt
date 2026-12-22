package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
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
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.client.createOutboundShipment
import com.faire.shipping.proto.ShipmentToUpdate
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val MEASUREMENTS = Measurements(
    massUnit = MassUnit.POUNDS,
    weight = 12.5,
    distanceUnit = DistanceUnit.INCHES,
    length = 10.0,
    width = 8.0,
    height = 6.0,
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class FakeShippingRPCServiceApisUpdateShipmentsBlockingServerTest {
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
    private lateinit var shippingRPCServiceApisUpdateShipmentsBlockingServer: FakeShippingRPCServiceApisUpdateShipmentsBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `UpdateShipments emits one ShipmentEvent per shipment in input order and threads request fields`() {
        val firstToken = Token.generate<SHIPMENT>()
        val secondToken = Token.generate<SHIPMENT>()
        // Seed the first shipment without a service so the update can populate one (the writer only
        // sets a service when none exists yet).
        serviceEventFixture.createOutboundShipment(shipmentToken = firstToken, service = null)
        serviceEventFixture.createOutboundShipment(shipmentToken = secondToken)
        eventBus.clearEvents<ShipmentEvent>()

        val request = UpdateShipmentsRpcRequest(
            shipments = listOf(
                ShipmentToUpdate(
                    shipmentToken = firstToken.id,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    service = "Ground",
                    trackingCode = "1Z-FIRST",
                    shippingLabelUrl = "https://labels/first.pdf",
                ),
                ShipmentToUpdate(
                    shipmentToken = secondToken.id,
                    brandProvidedShippingProviderName = "Local Courier",
                    trackingCode = "BPC-SECOND",
                ),
            ),
        )

        val response = shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(request)

        val events = eventBus.takeEvents<ShipmentEvent>()
        assertThat(events).hasSize(2)

        val first = events[0]
        assertThat(first.token).isEqualTo(firstToken)
        assertThat(first.provider).isEqualTo(ShipmentCarrier.UPS)
        assertThat(first.service).isEqualTo("Ground")
        assertThat(first.trackingCode).isEqualTo("1Z-FIRST")
        assertThat(first.shippingLabelUrl).isEqualTo("https://labels/first.pdf")

        val second = events[1]
        assertThat(second.token).isEqualTo(secondToken)
        assertThat(second.brandProvidedShippingProviderName).isEqualTo("Local Courier")
        assertThat(second.trackingCode).isEqualTo("BPC-SECOND")

        assertThat(response.shipmentEvents.map { it.token })
            .containsExactlyElementsOf(events.map { it.token.id })
    }

    @Test
    fun `UpdateShipments emits a full snapshot, preserving fields the update does not touch`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val brandOwnerToken = Token.generate<BRAND>()
        val created = serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = brandOwnerToken,
            provider = ShipmentCarrier.FEDEX,
            service = "FEDEX_GROUND",
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
            brandCurrency = "USD",
            retailerCurrency = "EUR",
            reportedCostBrandMinor = 1_500L,
            packagingAndHandlingFeeBrandMinor = 250L,
        )
        eventBus.clearEvents<ShipmentEvent>()

        // The update only carries a new tracking code — nothing else.
        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = shipmentToken.id, trackingCode = "1Z-UPDATED")),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        // Updated field reflects the request...
        assertThat(event.trackingCode).isEqualTo("1Z-UPDATED")
        // ...the version is bumped past the create event...
        assertThat(event.version).isEqualTo(created.version + 1)
        // ...and every untouched field carries over from the created snapshot rather than resetting.
        assertThat(event.owningEntityIdentifier).isEqualTo(brandOwnerToken)
        assertThat(event.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(event.service).isEqualTo("FEDEX_GROUND")
        assertThat(event.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.SHIP_WITH_FAIRE)
        assertThat(event.labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.FAIRE)
        assertThat(event.isShipWithFaire).isTrue()
        assertThat(event.brandCurrency).isEqualTo("USD")
        assertThat(event.retailerCurrency).isEqualTo("EUR")
        assertThat(event.reportedCostBrandMinor).isEqualTo(1_500L)
        assertThat(event.packagingAndHandlingFeeBrandMinor).isEqualTo(250L)
    }

    @Test
    fun `outbound fixture derives Faire metadata for fulfilled-by-Faire shipments`() {
        val event = serviceEventFixture.createOutboundShipment(
            fulfillmentMethod = Shipment.FulfillmentMethod.FULFILLED_BY_FAIRE,
        )

        assertThat(event.isShipWithFaire).isTrue()
        assertThat(event.labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.FAIRE)
    }

    @Test
    fun `UpdateShipments applies costUpdate onto the emitted snapshot`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
            brandCurrency = "USD",
            reportedCostBrandMinor = 100L,
            coveredCostShownBrandMinor = 0L,
            packagingAndHandlingFeeBrandMinor = 0L,
        )
        eventBus.clearEvents<ShipmentEvent>()

        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToUpdate(
                        shipmentToken = shipmentToken.id,
                        costUpdate = ShipmentToUpdate.CostUpdate(
                            coveredCostShownToBrand = FaireMoney(amountCents = 500L, currency = "USD"),
                            reportedBrandCost = FaireMoney(amountCents = 200L, currency = "USD"),
                            packagingAndHandlingBrandCost = FaireMoney(amountCents = 250L, currency = "USD"),
                        ),
                    ),
                ),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.coveredCostShownBrandMinor).isEqualTo(500L)
        assertThat(event.reportedCostBrandMinor).isEqualTo(200L)
        assertThat(event.packagingAndHandlingFeeBrandMinor).isEqualTo(250L)
    }

    @Test
    fun `UpdateShipments leaves cost fields unchanged when the request carries no costUpdate`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            reportedCostBrandMinor = 100L,
            coveredCostShownBrandMinor = 300L,
            packagingAndHandlingFeeBrandMinor = 50L,
        )
        eventBus.clearEvents<ShipmentEvent>()

        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = shipmentToken.id, trackingCode = "1Z-NEW")),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.coveredCostShownBrandMinor).isEqualTo(300L)
        assertThat(event.reportedCostBrandMinor).isEqualTo(100L)
        assertThat(event.packagingAndHandlingFeeBrandMinor).isEqualTo(50L)
    }

    @Test
    fun `UpdateShipments applies retailerCurrency and leaves it unchanged when the request omits it`() {
        val converted = Token.generate<SHIPMENT>()
        val untouched = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = converted, retailerCurrency = "USD")
        serviceEventFixture.createOutboundShipment(shipmentToken = untouched, retailerCurrency = "USD")
        eventBus.clearEvents<ShipmentEvent>()

        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToUpdate(shipmentToken = converted.id, retailerCurrency = "CAD"),
                    ShipmentToUpdate(shipmentToken = untouched.id, trackingCode = "1Z-NEW"),
                ),
            ),
        )

        val events = eventBus.takeEvents<ShipmentEvent>().associateBy { it.token }
        assertThat(events.getValue(converted).retailerCurrency).isEqualTo("CAD")
        assertThat(events.getValue(untouched).retailerCurrency).isEqualTo("USD")
    }

    @Test
    fun `UpdateShipments keeps an existing carrier service and only sets it when previously absent`() {
        val withService = Token.generate<SHIPMENT>()
        val withoutService = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = withService, service = "FEDEX_GROUND")
        serviceEventFixture.createOutboundShipment(shipmentToken = withoutService, service = null)
        eventBus.clearEvents<ShipmentEvent>()

        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(
                    ShipmentToUpdate(shipmentToken = withService.id, service = "UPS_GROUND"),
                    ShipmentToUpdate(shipmentToken = withoutService.id, service = "UPS_GROUND"),
                ),
            ),
        )

        val events = eventBus.takeEvents<ShipmentEvent>().associateBy { it.token }
        // Existing service is preserved; the update does not overwrite it.
        assertThat(events.getValue(withService).service).isEqualTo("FEDEX_GROUND")
        // A previously-absent service is populated from the request.
        assertThat(events.getValue(withoutService).service).isEqualTo("UPS_GROUND")
    }

    @Test
    fun `UpdateShipments advances a non-carrier-data shipment to SHIPMENT_COSTS_FINALIZED on inTransitAt`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = token,
            state = ShipmentState.State.NEW,
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
        )
        eventBus.clearEvents<ShipmentEvent>()

        val inTransitMillis = 1_700_000_000_000L
        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = token.id, inTransitAt = inTransitMillis)),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        // A SOYO shipment is not waiting on carrier data, so going in-transit also finalizes costs,
        // mirroring RealShipmentAdvancer.advanceToInTransit.
        assertThat(event.state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(event.inTransitAt?.millis).isEqualTo(inTransitMillis)
    }

    @Test
    fun `UpdateShipments keeps a carrier-data shipment at IN_TRANSIT on inTransitAt`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = token,
            state = ShipmentState.State.NEW,
            fulfillmentMethod = Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT,
        )
        eventBus.clearEvents<ShipmentEvent>()

        val inTransitMillis = 1_700_000_000_000L
        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = token.id, inTransitAt = inTransitMillis)),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        // Auto-reimbursement shipments wait on carrier data before finalizing costs, so they stay in transit.
        assertThat(event.state).isEqualTo(ShipmentState.State.IN_TRANSIT)
        assertThat(event.inTransitAt?.millis).isEqualTo(inTransitMillis)
    }

    @Test
    fun `UpdateShipments moves a shipment to DELIVERED on deliveredAt and backfills inTransitAt`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = token, state = ShipmentState.State.NEW)
        eventBus.clearEvents<ShipmentEvent>()

        val deliveredMillis = 1_700_000_500_000L
        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = token.id, deliveredAt = deliveredMillis)),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.state).isEqualTo(ShipmentState.State.DELIVERED)
        assertThat(event.deliveredAt?.millis).isEqualTo(deliveredMillis)
        // A delivery without a prior in-transit timestamp backfills inTransitAt so the snapshot is consistent.
        assertThat(event.inTransitAt?.millis).isEqualTo(deliveredMillis)
    }

    @Test
    fun `UpdateShipments keeps a carrier-data shipment at IN_TRANSIT on deliveredAt but records deliveredAt`() {
        val token = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = token,
            state = ShipmentState.State.NEW,
            fulfillmentMethod = Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT,
        )
        eventBus.clearEvents<ShipmentEvent>()

        val deliveredMillis = 1_700_000_500_000L
        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(
                shipments = listOf(ShipmentToUpdate(shipmentToken = token.id, deliveredAt = deliveredMillis)),
            ),
        )

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        // Mirrors RealShipmentAdvancer.advanceToDelivered: a shipment still waiting on carrier data
        // records deliveredAt (and the backfilled inTransitAt) but stays in transit.
        assertThat(event.state).isEqualTo(ShipmentState.State.IN_TRANSIT)
        assertThat(event.deliveredAt?.millis).isEqualTo(deliveredMillis)
        assertThat(event.inTransitAt?.millis).isEqualTo(deliveredMillis)
    }

    @Test
    fun `UpdateShipments reports shipmentsWithNewMeasurements only for shipments carrying measurements`() {
        val withMeasurements = Token.generate<SHIPMENT>()
        val withoutMeasurements = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = withMeasurements)
        serviceEventFixture.createOutboundShipment(shipmentToken = withoutMeasurements)
        eventBus.clearEvents<ShipmentEvent>()

        val request = UpdateShipmentsRpcRequest(
            shipments = listOf(
                ShipmentToUpdate(
                    shipmentToken = withMeasurements.id,
                    measurements = MEASUREMENTS,
                ),
                ShipmentToUpdate(
                    shipmentToken = withoutMeasurements.id,
                ),
            ),
        )

        val response = shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(request)

        assertThat(response.shipmentsWithNewMeasurements).containsExactly(withMeasurements.id)
        assertThat(eventBus.takeEvents<ShipmentEvent>().map { it.token })
            .contains(withMeasurements, withoutMeasurements)
    }

    @Test
    fun `UpdateShipments returns no events for an empty request`() {
        val response = shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(
            UpdateShipmentsRpcRequest(),
        )

        assertThat(response.shipmentEvents).isEmpty()
        assertThat(response.shipmentsWithNewMeasurements).isEmpty()
        assertThat(eventBus.takeEvents<ShipmentEvent>()).isEmpty()
    }

    @Test
    fun `UpdateShipments records the request on the recorder`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(shipmentToken = shipmentToken)
        val request = UpdateShipmentsRpcRequest(
            shipments = listOf(ShipmentToUpdate(shipmentToken = shipmentToken.id)),
        )

        shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(request)

        assertThat(requestRecorder.takeRequests(ShippingRPCServiceApisClient::UpdateShipments))
            .containsExactly(request)
    }

    @Test
    fun `UpdateShipments throws when recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::UpdateShipments) {
            IllegalStateException("vendor down")
        }
        val request = UpdateShipmentsRpcRequest(
            shipments = listOf(ShipmentToUpdate(shipmentToken = Token.generate<SHIPMENT>().id)),
        )

        assertThatThrownBy { shippingRPCServiceApisUpdateShipmentsBlockingServer.UpdateShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("vendor down")
    }
}
