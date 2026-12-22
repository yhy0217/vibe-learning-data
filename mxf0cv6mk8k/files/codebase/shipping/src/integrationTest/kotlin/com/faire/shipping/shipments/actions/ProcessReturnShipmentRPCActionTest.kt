package com.faire.shipping.shipments.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ProcessReturnShipmentRpcRequest
import com.faire.shipping.proto.ProcessReturnShipmentRpcResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ProcessReturnShipmentRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var action: ProcessReturnShipmentRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Test
    fun `stamps returnProcessedAt on all supplied shipments`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentTokens = transactor.callPrimary { session ->
            listOf(
                dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token,
                dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token,
            )
        }

        processReturn(
            ProcessReturnShipmentRpcRequest(shipmentTokens = shipmentTokens.map { it.id }),
        )

        transactor.callPrimaryReadOnly { session ->
            for (token in shipmentTokens) {
                val dbShipment = ShippingShipmentQueries.findByToken(session, token)
                assertThat(dbShipment.returnProcessedAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `empty shipment list raises an exception`() {
        assertThatThrownBy {
            processReturn(ProcessReturnShipmentRpcRequest(shipmentTokens = listOf()))
        }.isBadRequest("shipmentTokens must not be empty")
    }

    @Test
    fun `unknown shipment token raises an exception`() {
        val fakeToken = Token.generate<SHIPMENT>()

        assertThatThrownBy {
            processReturn(
                ProcessReturnShipmentRpcRequest(shipmentTokens = listOf(fakeToken.id)),
            )
        }.isBadRequest("One or more shipment tokens were not found")
    }

    private fun processReturn(request: ProcessReturnShipmentRpcRequest): ProcessReturnShipmentRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.ProcessReturnShipment(request)
        }
}
