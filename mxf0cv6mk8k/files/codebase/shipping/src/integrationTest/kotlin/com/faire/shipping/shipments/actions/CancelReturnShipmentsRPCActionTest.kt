package com.faire.shipping.shipments.actions

import com.faire.api.isBadRequest
import com.faire.api.isPreconditionFailed
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentState
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.CancelReturnShipmentsRpcRequest
import com.faire.shipping.proto.CancelReturnShipmentsRpcResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CancelReturnShipmentsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: CancelReturnShipmentsRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `cancels retailer-owned return shipments`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentTokens = transactor.callPrimary { session ->
            listOf(
                dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token,
                dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token,
            )
        }

        cancelReturnShipments(shipmentTokens)

        assertThat(shipmentTokens.map(::cancelledAt)).containsOnly(clock.currentDateTime())
    }

    @Test
    fun `keeps the original cancellation time of an already cancelled shipment`() {
        val retailerToken = shippingRetailerSeeder.create()
        val originallyCancelledAt = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken)
            dbShipment.cancelledAt = originallyCancelledAt
            session.update(dbShipment)
            dbShipment.token
        }
        clock.advance(1, TimeUnit.HOURS)

        cancelReturnShipments(listOf(shipmentToken))

        assertThat(cancelledAt(shipmentToken)).isEqualTo(originallyCancelledAt)
    }

    @Test
    fun `rejects a brand-owned shipment and writes nothing`() {
        val brandToken = shippingBrandSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session, brandOwnerToken = brandToken).token
        }

        assertThatThrownBy { cancelReturnShipments(listOf(shipmentToken)) }
            .isBadRequest("Only retailer-owned return shipments can be cancelled")

        assertThat(cancelledAt(shipmentToken)).isNull()
    }

    @Test
    fun `rejects cancellation when the shipment has reached in-transit`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken)
            dbShipment.state = ShipmentState.State.IN_TRANSIT
            session.update(dbShipment)
            dbShipment.token
        }

        assertThatThrownBy { cancelReturnShipments(listOf(shipmentToken)) }
            .isPreconditionFailed()
            .hasMessage("Shipment is in transit, cancellation is no longer allowed")

        assertThat(cancelledAt(shipmentToken)).isNull()
    }

    @Test
    fun `rejects an empty shipment list`() {
        assertThatThrownBy { cancelReturnShipments(listOf()) }
            .isBadRequest("shipmentTokens must not be empty")
    }

    private fun cancelledAt(shipmentToken: Token<SHIPMENT>): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByToken(session, shipmentToken).cancelledAt
        }

    private fun cancelReturnShipments(shipmentTokens: List<Token<SHIPMENT>>): CancelReturnShipmentsRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.CancelReturnShipments(CancelReturnShipmentsRpcRequest(shipmentTokens = shipmentTokens.map { it.id }))
        }
}
