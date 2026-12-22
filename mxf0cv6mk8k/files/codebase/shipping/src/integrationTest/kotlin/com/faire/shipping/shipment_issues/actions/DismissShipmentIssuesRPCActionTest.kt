package com.faire.shipping.shipment_issues.actions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.ShipmentIssueType.DUTIES_PAYMENT_REQUESTED
import com.faire.shipments.DbShipmentIssue
import com.faire.shipments.ShipmentIssueQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.DismissShipmentIssuesRpcRequest
import com.faire.shipping.proto.DismissShipmentIssuesRpcResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DismissShipmentIssuesRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: DismissShipmentIssuesRPCAction

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentIssueFactory: DbShipmentIssue.Factory

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `routes a multi-owner batch per owner and dismisses every issue`() {
        val shipmentA = createOwnedShipmentWithIssue()
        val shipmentB = createOwnedShipmentWithIssue()

        val response = dismiss(
            DismissShipmentIssuesRpcRequest(
                shipmentTokens = listOf(shipmentA.id, shipmentB.id),
                issueType = DUTIES_PAYMENT_REQUESTED,
            ),
        )

        assertThat(response.shipmentIssueEventsJson).isNotNull()
        transactor.callPrimaryReadOnly { session ->
            for (shipmentToken in listOf(shipmentA, shipmentB)) {
                assertThat(ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single().dismissedAt)
                    .isNotNull()
            }
        }
    }

    @Test
    fun `dismisses matching undismissed issues and returns events json`() {
        val shipmentToken = createOwnedShipmentWithIssue()

        val response = dismiss(
            DismissShipmentIssuesRpcRequest(
                shipmentTokens = listOf(shipmentToken.id),
                issueType = DUTIES_PAYMENT_REQUESTED,
            ),
        )

        assertThat(response.shipmentIssueEventsJson).isNotNull()
        transactor.callPrimaryReadOnly { session ->
            val issue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()
            assertThat(issue.dismissedAt).isNotNull()
        }
    }

    @Test
    fun `returns null json when no matching issues exist`() {
        val response = dismiss(
            DismissShipmentIssuesRpcRequest(
                shipmentTokens = listOf(createOwnedShipment().id),
                issueType = DUTIES_PAYMENT_REQUESTED,
            ),
        )

        assertThat(response.shipmentIssueEventsJson).isNull()
    }

    @Test
    fun `skips already-dismissed issues`() {
        val shipmentToken = createOwnedShipment()
        transactor.callPrimary { session ->
            val issue = dbShipmentIssueFactory.create(session, shipmentToken, DUTIES_PAYMENT_REQUESTED, clock.currentDateTime())
            issue.dismissedAt = clock.currentDateTime()
            session.update(issue)
        }

        val response = dismiss(
            DismissShipmentIssuesRpcRequest(
                shipmentTokens = listOf(shipmentToken.id),
                issueType = DUTIES_PAYMENT_REQUESTED,
            ),
        )

        assertThat(response.shipmentIssueEventsJson).isNull()
    }

    private fun dismiss(request: DismissShipmentIssuesRpcRequest): DismissShipmentIssuesRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.DismissShipmentIssues(request)
        }

    private fun createOwnedShipmentWithIssue(): Token<SHIPMENT> {
        val shipmentToken = createOwnedShipment()
        transactor.callPrimary { session ->
            dbShipmentIssueFactory.create(session, shipmentToken, DUTIES_PAYMENT_REQUESTED, clock.currentDateTime())
        }
        return shipmentToken
    }

    private fun createOwnedShipment(): Token<SHIPMENT> {
        val brandToken = shippingBrandSeeder.create()
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session, brandOwnerToken = brandToken).token
        }
    }
}
