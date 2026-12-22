package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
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
import com.faire.core.time.Clock
import com.faire.core.time.TestClockModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.client.createOutboundShipment
import com.faire.shipping.client.singleShipmentOrNull
import com.faire.shipping.proto.FaireCostsByShipmentToken
import com.faire.shipping.proto.FinalizeShipmentCostsRpcRequest
import com.faire.shipping.proto.ShipmentToUpdate
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class FakeShippingRPCServiceApisFinalizeShipmentCostsBlockingServerTest {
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
    private lateinit var shippingRPCServiceApisFinalizeShipmentCostsBlockingServer: FakeShippingRPCServiceApisFinalizeShipmentCostsBlockingServer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: Clock

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `applies faire costs from FaireCostsByShipmentToken to the replicated event`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
        )
        eventBus.takeEvents<ShipmentEvent>() // drain the create-event publication

        val request = FinalizeShipmentCostsRpcRequest(
            brandOrderToken = Token.generate<BRAND_ORDER>().id,
            shipmentTokens = listOf(shipmentToken.id),
            faireCostsByShipmentToken = listOf(
                FaireCostsByShipmentToken(
                    shipmentToken = shipmentToken.id,
                    faireCostInBrandCurrency = FaireMoney(amountCents = 4_50L, currency = "USD"),
                    faireCostInUsd = FaireMoney(amountCents = 4_50L, currency = "USD"),
                ),
            ),
        )

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(request)

        val updated = checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken))
        assertThat(updated.faireCostBrandMinor).isEqualTo(4_50L)
        assertThat(updated.faireCostUsdMinor).isEqualTo(4_50L)
    }

    @Test
    fun `advances unfinalized shipments to SHIPMENT_COSTS_FINALIZED and backfills inTransitAt`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            state = ShipmentState.State.NEW,
        )
        eventBus.takeEvents<ShipmentEvent>()

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
            FinalizeShipmentCostsRpcRequest(
                brandOrderToken = Token.generate<BRAND_ORDER>().id,
                shipmentTokens = listOf(shipmentToken.id),
            ),
        )

        val updated = checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken))
        assertThat(updated.state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(updated.inTransitAt).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `preserves existing inTransitAt when advancing to SHIPMENT_COSTS_FINALIZED`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val existingInTransitAt = DateTime(1_700_000_000_000L)
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            state = ShipmentState.State.IN_TRANSIT,
            inTransitAt = existingInTransitAt,
        )
        eventBus.takeEvents<ShipmentEvent>()

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
            FinalizeShipmentCostsRpcRequest(
                brandOrderToken = Token.generate<BRAND_ORDER>().id,
                shipmentTokens = listOf(shipmentToken.id),
            ),
        )

        val updated = checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken))
        assertThat(updated.state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(updated.inTransitAt).isEqualTo(existingInTransitAt)
    }

    @Test
    fun `advances delivered shipments to DELIVERED when deliveredAt is already present`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            state = ShipmentState.State.NEW,
            deliveredAt = DateTime(123L),
        )
        eventBus.takeEvents<ShipmentEvent>()

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
            FinalizeShipmentCostsRpcRequest(
                brandOrderToken = Token.generate<BRAND_ORDER>().id,
                shipmentTokens = listOf(shipmentToken.id),
            ),
        )

        assertThat(checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken)).state)
            .isEqualTo(ShipmentState.State.DELIVERED)
    }

    @Test
    fun `leaves already-finalized shipments unchanged`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            state = ShipmentState.State.SHIPMENT_COSTS_FINALIZED,
        )
        eventBus.takeEvents<ShipmentEvent>()

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
            FinalizeShipmentCostsRpcRequest(
                brandOrderToken = Token.generate<BRAND_ORDER>().id,
                shipmentTokens = listOf(shipmentToken.id),
            ),
        )

        assertThat(checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken)).state)
            .isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(eventBus.takeEvents<ShipmentEvent>()).isEmpty()
    }

    @Test
    fun `publishes one final snapshot when folding faire costs, advancement, and shipment updates`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = shipmentToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
            state = ShipmentState.State.NEW,
            trackingCode = "OLD",
            provider = ShipmentCarrier.UPS,
        )
        eventBus.clearEvents<ShipmentEvent>()

        val response = shippingRPCServiceApisFinalizeShipmentCostsBlockingServer
            .FinalizeShipmentCostsBackendRequest(
                FinalizeShipmentCostsRpcRequest(
                    brandOrderToken = Token.generate<BRAND_ORDER>().id,
                    shipmentTokens = listOf(shipmentToken.id),
                    faireCostsByShipmentToken = listOf(
                        FaireCostsByShipmentToken(
                            shipmentToken = shipmentToken.id,
                            faireCostInBrandCurrency = FaireMoney(amountCents = 4_50L, currency = "USD"),
                            faireCostInUsd = FaireMoney(amountCents = 4_50L, currency = "USD"),
                        ),
                    ),
                    shipmentUpdates = listOf(
                        ShipmentToUpdate(
                            shipmentToken = shipmentToken.id,
                            trackingCode = "NEW",
                            provider = ShipmentCarrier.FEDEX.name,
                            costUpdate = ShipmentToUpdate.CostUpdate(
                                reportedBrandCost = FaireMoney(amountCents = 10_00L, currency = "USD"),
                            ),
                        ),
                    ),
                ),
            )

        val published = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(published.state).isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
        assertThat(published.inTransitAt).isEqualTo(clock.currentDateTime())
        assertThat(published.faireCostBrandMinor).isEqualTo(4_50L)
        assertThat(published.faireCostUsdMinor).isEqualTo(4_50L)
        assertThat(published.trackingCode).isEqualTo("NEW")
        assertThat(published.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(published.reportedCostBrandMinor).isEqualTo(10_00L)
        assertThat(response.shipmentEvents.map { it.token }).containsExactly(shipmentToken.id)
        assertThat(response.shipmentEvents.single().state)
            .isEqualTo(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
    }

    @Test
    fun `applies per-shipment cost and tracking updates and returns events in input order`() {
        val firstToken = Token.generate<SHIPMENT>()
        val secondToken = Token.generate<SHIPMENT>()
        serviceEventFixture.createOutboundShipment(
            shipmentToken = firstToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            fulfillmentMethod = Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT,
            trackingCode = "OLD-1",
            provider = ShipmentCarrier.UPS,
        )
        serviceEventFixture.createOutboundShipment(
            shipmentToken = secondToken,
            owningEntityIdentifier = Token.generate<BRAND>(),
            fulfillmentMethod = Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT,
            trackingCode = "OLD-2",
            provider = ShipmentCarrier.UPS,
        )
        eventBus.takeEvents<ShipmentEvent>()

        val request = FinalizeShipmentCostsRpcRequest(
            brandOrderToken = Token.generate<BRAND_ORDER>().id,
            shipmentTokens = listOf(firstToken.id, secondToken.id),
            shipmentUpdates = listOf(
                ShipmentToUpdate(
                    shipmentToken = firstToken.id,
                    trackingCode = "NEW-1",
                    provider = ShipmentCarrier.FEDEX.name,
                    costUpdate = ShipmentToUpdate.CostUpdate(
                        reportedBrandCost = FaireMoney(amountCents = 10_00L, currency = "USD"),
                    ),
                ),
                ShipmentToUpdate(
                    shipmentToken = secondToken.id,
                    trackingCode = "NEW-2",
                    costUpdate = ShipmentToUpdate.CostUpdate(
                        reportedBrandCost = FaireMoney(amountCents = 20_00L, currency = "USD"),
                        packagingAndHandlingBrandCost = FaireMoney(amountCents = 1_00L, currency = "USD"),
                    ),
                ),
            ),
        )

        val response = shippingRPCServiceApisFinalizeShipmentCostsBlockingServer
            .FinalizeShipmentCostsBackendRequest(request)

        assertThat(response.shipmentEvents.map { it.token })
            .containsExactly(firstToken.id, secondToken.id)

        val firstUpdated = checkNotNull(serviceEventFixture.singleShipmentOrNull(firstToken))
        assertThat(firstUpdated.trackingCode).isEqualTo("NEW-1")
        assertThat(firstUpdated.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(firstUpdated.reportedCostBrandMinor).isEqualTo(10_00L)

        val secondUpdated = checkNotNull(serviceEventFixture.singleShipmentOrNull(secondToken))
        assertThat(secondUpdated.trackingCode).isEqualTo("NEW-2")
        assertThat(secondUpdated.reportedCostBrandMinor).isEqualTo(20_00L)
        assertThat(secondUpdated.packagingAndHandlingFeeBrandMinor).isEqualTo(1_00L)
    }

    @Test
    fun `records the request on the recorder`() {
        val request = FinalizeShipmentCostsRpcRequest(
            brandOrderToken = Token.generate<BRAND_ORDER>().id,
        )

        shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(request)

        assertThat(
            requestRecorder.takeRequests(ShippingRPCServiceApisClient::FinalizeShipmentCostsBackendRequest),
        ).containsExactly(request)
    }

    @Test
    fun `throws when the recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::FinalizeShipmentCostsBackendRequest) {
            IllegalStateException("downstream down")
        }

        assertThatThrownBy {
            shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
                FinalizeShipmentCostsRpcRequest(
                    brandOrderToken = Token.generate<BRAND_ORDER>().id,
                ),
            )
        }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("downstream down")
    }

    @Test
    fun `requires brandOrderToken`() {
        assertThatThrownBy {
            shippingRPCServiceApisFinalizeShipmentCostsBlockingServer.FinalizeShipmentCostsBackendRequest(
                FinalizeShipmentCostsRpcRequest(),
            )
        }.isInstanceOf(IllegalStateException::class.java)
    }
}
