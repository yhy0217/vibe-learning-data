package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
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
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToCreate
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
internal class FakeShippingRPCServiceApisCreateShipmentsBlockingServerTest {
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
    private lateinit var shippingRPCServiceApisCreateShipmentsBlockingServer: FakeShippingRPCServiceApisCreateShipmentsBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `CreateShipments keeps a pallet on ship on your own and carries its shipment type`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    shipmentType = Shipment.ShipmentType.PALLET,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "PRO-12345",
                    brandPrice = FaireMoney(amountCents = 40_00L, currency = "USD"),
                ),
            ),
        )

        shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        val pallet = eventBus.takeEvents<ShipmentEvent>().single()
        with(pallet) {
            assertThat(fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN)
            assertThat(shipmentType).isEqualTo(Shipment.ShipmentType.PALLET)
            assertThat(labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.BRAND)
            assertThat(isShipWithFaire).isFalse()
            // Pallet is merchant-funded like parcel SOYO, so the reported cost is set at creation.
            assertThat(reportedCostBrandMinor).isEqualTo(40_00L)
        }
    }

    @Test
    fun `CreateShipments emits one ShipmentEvent per shipment in input order and threads request fields`() {
        val brandOwnerToken = Token.generate<BRAND>()
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = brandOwnerToken.id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    service = "Ground",
                    trackingCode = "1Z-FIRST",
                    brandPrice = FaireMoney(amountCents = 30_00L, currency = "USD"),
                    coveredCostShownToBrand = FaireMoney(amountCents = 25_00L, currency = "USD"),
                ),
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.FEDEX.easyPostName,
                    service = "FEDEX_GROUND",
                    trackingCode = "FX-SECOND",
                ),
            ),
        )

        val response = shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        val events = eventBus.takeEvents<ShipmentEvent>()
        assertThat(events).hasSize(2)

        val soyo = events[0]
        assertThat(soyo.owningEntityIdentifier).isEqualTo(brandOwnerToken)
        assertThat(soyo.provider).isEqualTo(ShipmentCarrier.UPS)
        assertThat(soyo.service).isEqualTo("Ground")
        assertThat(soyo.trackingCode).isEqualTo("1Z-FIRST")
        assertThat(soyo.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN)
        assertThat(soyo.labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.BRAND)
        assertThat(soyo.isShipWithFaire).isFalse()
        // SOYO threads brand currency, covered cost, and brand price as the reported cost.
        assertThat(soyo.brandCurrency).isEqualTo("USD")
        assertThat(soyo.coveredCostShownBrandMinor).isEqualTo(25_00L)
        assertThat(soyo.reportedCostBrandMinor).isEqualTo(30_00L)

        // 3PB leaves the reported cost null (finalized later), unlike the merchant-funded SOYO path.
        assertThat(events[1].reportedCostBrandMinor).isNull()

        val thirdPartyBilling = events[1]
        assertThat(thirdPartyBilling.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(thirdPartyBilling.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.THIRD_PARTY_BILLING)
        assertThat(thirdPartyBilling.labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.FAIRE)
        assertThat(thirdPartyBilling.isShipWithFaire).isTrue()

        assertThat(response.shipmentEvents.map { it.token })
            .containsExactlyElementsOf(events.map { it.token.id })
    }

    @Test
    fun `CreateShipments demuxes third party billing to FAIRE-purchased ship-with-Faire`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1Z-3PB",
                ),
            ),
        )

        shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.THIRD_PARTY_BILLING)
        assertThat(event.labelPurchasedBy).isEqualTo(Shipment.LabelPurchasedBy.FAIRE)
        assertThat(event.isShipWithFaire).isTrue()
        // 3PB cost is finalized later, so the reported cost must stay null rather than default to 0.
        assertThat(event.reportedCostBrandMinor).isNull()
    }

    @Test
    fun `CreateShipments threads non-USD brand currency onto the event`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "EUR",
            retailerCurrency = "EUR",
            destinationAddressToken = Token.generate<ADDRESS>().id,
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1Z-EUR",
                    brandPrice = FaireMoney(amountCents = 12_00L, currency = "EUR"),
                ),
            ),
        )

        shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        val event = eventBus.takeEvents<ShipmentEvent>().single()
        assertThat(event.brandCurrency).isEqualTo("EUR")
        assertThat(event.reportedCostBrandMinor).isEqualTo(12_00L)
    }

    @Test
    fun `CreateShipments returns no events for an empty request`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
        )

        val response = shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        assertThat(response.shipmentEvents).isEmpty()
        assertThat(eventBus.takeEvents<ShipmentEvent>()).isEmpty()
    }

    @Test
    fun `CreateShipments records the request on the recorder`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
        )

        shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request)

        assertThat(requestRecorder.takeRequests(ShippingRPCServiceApisClient::CreateShipments))
            .containsExactly(request)
    }

    @Test
    fun `CreateShipments throws when recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::CreateShipments) {
            IllegalStateException("vendor down")
        }
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
        )

        assertThatThrownBy { shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("vendor down")
    }

    @Test
    fun `CreateShipments rejects ship-with-Faire shipments and points to the BuySwfRate RPC`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            destinationAddressToken = Token.generate<ADDRESS>().id,
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                    isShipWithFaire = true,
                    provider = ShipmentCarrier.FEDEX.easyPostName,
                    trackingCode = "FX-SWF",
                ),
            ),
        )

        assertThatThrownBy { shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("BuySwfRate")
        assertThat(eventBus.takeEvents<ShipmentEvent>()).isEmpty()
    }

    @Test
    fun `CreateShipments requires a destination address token like the real factory`() {
        val request = CreateShipmentsRpcRequest(
            brandOwnerToken = Token.generate<BRAND>().id,
            brandCurrency = "USD",
            retailerCurrency = "USD",
            shipments = listOf(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1Z-NO-DEST",
                ),
            ),
        )

        assertThatThrownBy { shippingRPCServiceApisCreateShipmentsBlockingServer.CreateShipments(request) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("destinationAddressToken")
        assertThat(eventBus.takeEvents<ShipmentEvent>()).isEmpty()
    }
}
