package com.faire.shipping.shipments.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.CreateShipmentsRpcResponse
import com.faire.shipping.proto.ShipmentToCreate
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CreateShipmentsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: CreateShipmentsRPCAction

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `creates each requested shipment for the brand owner and returns its event`() {
        val response = createShipments(
            request(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1ZCREATEUPS",
                ),
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    provider = ShipmentCarrier.FEDEX.easyPostName,
                    trackingCode = "FEDEXCREATE",
                ),
            ),
        )

        assertThat(response.shipmentEvents).hasSize(2)
        assertThat(response.shipmentEvents.map { it.state }).containsOnly(ShipmentState.State.NEW)
        val shipmentTokens = response.shipmentEvents.map { it.token!!.toToken<SHIPMENT>() }
        assertThat(shipmentTokens).doesNotHaveDuplicates()

        val replicatedEvents = response.shipmentEvents.map { gson.fromJson<ShipmentEvent>(it.eventJson!!) }
        assertThat(replicatedEvents.map { it.token }).containsExactlyElementsOf(shipmentTokens)
        assertThat(replicatedEvents.map { it.provider to it.trackingCode }).containsExactly(
            ShipmentCarrier.UPS to "1ZCREATEUPS",
            ShipmentCarrier.FEDEX to "FEDEXCREATE",
        )
        assertThat(replicatedEvents.map { it.performCerReplication }).containsOnly(false)

        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { ShippingShipmentQueries.findByToken(session, it) }
            assertThat(dbShipments.map { it.brandOwnerToken() }).containsOnly(brandToken)
            assertThat(dbShipments.map { it.fulfillmentMethod })
                .containsOnly(Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN)
            assertThat(dbShipments.map { it.provider to it.trackingCode }).containsExactly(
                ShipmentCarrier.UPS to "1ZCREATEUPS",
                ShipmentCarrier.FEDEX to "FEDEXCREATE",
            )
        }
    }

    @Test
    fun `persists palletCount for a third party billing shipment`() {
        val response = createShipments(
            request(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1ZTPBPALLET",
                    palletCount = 3,
                ),
            ),
        )

        val shipmentToken = response.shipmentEvents.single().token!!.toToken<SHIPMENT>()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.fulfillmentMethod).isEqualTo(Shipment.FulfillmentMethod.THIRD_PARTY_BILLING)
            assertThat(dbShipment.palletCount).isEqualTo(3)
        }
    }

    @Test
    fun `persists shipmentType and defaults it to PARCEL when unset or unknown`() {
        val response = createShipments(
            request(
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1ZTPBPALLETTYPE",
                    shipmentType = Shipment.ShipmentType.PALLET,
                ),
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1ZTPBPARCELTYPE",
                ),
                ShipmentToCreate(
                    fulfillmentMethod = Shipment.FulfillmentMethod.THIRD_PARTY_BILLING,
                    provider = ShipmentCarrier.UPS.easyPostName,
                    trackingCode = "1ZTPBUNKNOWNTYPE",
                    shipmentType = Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN,
                ),
            ),
        )

        val shipmentTokens = response.shipmentEvents.map { it.token!!.toToken<SHIPMENT>() }
        transactor.callPrimaryReadOnly { session ->
            assertThat(shipmentTokens.map { ShippingShipmentQueries.findByToken(session, it).shipmentType })
                .containsExactly(
                    Shipment.ShipmentType.PALLET,
                    Shipment.ShipmentType.PARCEL,
                    Shipment.ShipmentType.PARCEL,
                )
        }
    }

    @Test
    fun `rejects a request without a brand owner`() {
        assertThatThrownBy {
            createShipments(
                request(
                    ShipmentToCreate(
                        fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                        provider = ShipmentCarrier.UPS.easyPostName,
                        trackingCode = "1ZCREATEUPS",
                    ),
                ).copy(brandOwnerToken = null),
            )
        }.isBadRequest("brandOwnerToken is required")
    }

    private fun request(vararg shipments: ShipmentToCreate): CreateShipmentsRpcRequest = CreateShipmentsRpcRequest(
        brandOwnerToken = brandToken.id,
        brandCurrency = "USD",
        retailerCurrency = "USD",
        destinationAddressToken = Token.generate<ADDRESS>().id,
        shipments = shipments.toList(),
    )

    private fun createShipments(request: CreateShipmentsRpcRequest): CreateShipmentsRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.CreateShipments(request)
        }
}
