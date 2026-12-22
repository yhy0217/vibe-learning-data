package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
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
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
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
internal class FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServerTest {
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
    private lateinit var shippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer: FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `BuyAndCreateReturnShipments emits one ShipmentEvent per parcel and threads request fields`() {
        val retailerToken = Token.generate<RETAILER>()
        val request = BuyAndCreateReturnShipmentsRpcRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            numberOfParcels = 2,
            carrier = ShipmentCarrier.UPS.easyPostName,
            carrierService = "Ground",
        )

        val response = shippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer.BuyAndCreateReturnShipments(request)

        val events = eventBus.takeEvents<ShipmentEvent>()
        assertThat(events).hasSize(2)
        assertThat(events).allSatisfy { event ->
            assertThat(event.owningEntityIdentifier).isEqualTo(retailerToken)
            assertThat(event.provider).isEqualTo(ShipmentCarrier.UPS)
            assertThat(event.service).isEqualTo("Ground")
        }
        assertThat(response.shipmentEvents).hasSize(2)
        assertThat(response.shipmentEvents.map { it.token })
            .containsExactlyElementsOf(events.map { it.token.id })
    }

    @Test
    fun `BuyAndCreateReturnShipments records the request on the recorder`() {
        val request = BuyAndCreateReturnShipmentsRpcRequest(
            retailerToken = Token.generate<RETAILER>().id,
            retailerCurrency = "USD",
            numberOfParcels = 1,
        )

        shippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer.BuyAndCreateReturnShipments(request)

        assertThat(requestRecorder.takeRequests(ShippingRPCServiceApisClient::BuyAndCreateReturnShipments))
            .containsExactly(request)
    }

    @Test
    fun `BuyAndCreateReturnShipments throws when recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::BuyAndCreateReturnShipments) {
            IllegalStateException("vendor down")
        }
        val request = BuyAndCreateReturnShipmentsRpcRequest(
            retailerToken = Token.generate<RETAILER>().id,
            retailerCurrency = "USD",
            numberOfParcels = 1,
        )

        assertThatThrownBy { shippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer.BuyAndCreateReturnShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("vendor down")
    }
}
