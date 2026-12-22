package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.TestEventBus
import com.faire.core.event.TestEventsModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServerTest {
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
    private lateinit var shippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer: FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `BuyAndCreateBuybackShipments emits one ShipmentEvent and threads request fields`() {
        val brandOwnerToken = Token.generate<BRAND>()
        val request = BuyAndCreateBuybackShipmentsRpcRequest(
            brandOwnerToken = brandOwnerToken.id,
            brandCurrency = "USD",
            carrier = ShipmentCarrier.UPS.easyPostName,
            carrierService = "Ground",
        )

        val response = shippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer.BuyAndCreateBuybackShipments(request)

        val events = eventBus.takeEvents<ShipmentEvent>()
        assertThat(events).hasSize(1)
        assertThat(events).allSatisfy { event ->
            assertThat(event.owningEntityIdentifier).isEqualTo(brandOwnerToken)
            assertThat(event.provider).isEqualTo(ShipmentCarrier.UPS)
            assertThat(event.service).isEqualTo("Ground")
        }
        assertThat(response.shipmentEvents).hasSize(1)
        assertThat(response.shipmentEvents.map { it.token })
            .containsExactlyElementsOf(events.map { it.token.id })
    }

    @Test
    fun `BuyAndCreateBuybackShipments records the request on the recorder`() {
        val request = BuyAndCreateBuybackShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
        )

        shippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer.BuyAndCreateBuybackShipments(request)

        assertThat(requestRecorder.takeRequests(ShippingRPCServiceApisClient::BuyAndCreateBuybackShipments))
            .containsExactly(request)
    }

    @Test
    fun `BuyAndCreateBuybackShipments throws when recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::BuyAndCreateBuybackShipments) {
            IllegalStateException("vendor down")
        }
        val request = BuyAndCreateBuybackShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
        )

        assertThatThrownBy { shippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer.BuyAndCreateBuybackShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("vendor down")
    }
}
