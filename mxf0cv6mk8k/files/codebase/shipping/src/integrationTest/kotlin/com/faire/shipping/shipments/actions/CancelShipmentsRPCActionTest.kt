package com.faire.shipping.shipments.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentState
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.ShipmentDocumentBatchQueries
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.pickups.jobs.CancelPickupsForCancelledShipmentsJob
import com.faire.shipping.proto.CancelShipmentsRpcRequest
import com.faire.shipping.proto.CancelShipmentsRpcResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CancelShipmentsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: CancelShipmentsRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var dbShipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
    }

    @Test
    fun `sets cancelledAt and cancels document batches`() {
        val retailerToken = shippingRetailerSeeder.create()
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        val shipmentTokens = transactor.callPrimary { session ->
            val shipment1 = dbShipmentFactory.create(session = session)
            shipment1.setOwningEntity(brandToken)
            shipment1.state = ShipmentState.State.NEW
            session.update(shipment1)
            val shipment2 = dbShipmentFactory.create(session = session)
            shipment2.setOwningEntity(brandToken)
            shipment2.state = ShipmentState.State.NEW
            session.update(shipment2)

            dbShipmentDocumentBatchFactory.create(
                session = session,
                brandOrderToken = brandOrderToken,
            )

            listOf(shipment1.token, shipment2.token)
        }

        cancelShipments(
            CancelShipmentsRpcRequest(
                brandOrderToken = brandOrderToken.id,
                shipmentTokens = shipmentTokens.map { it.id },
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            for (token in shipmentTokens) {
                val dbShipment = ShippingShipmentQueries.findByToken(session, token)
                assertThat(dbShipment.cancelledAt).isEqualTo(clock.currentDateTime())
            }

            val batches = ShipmentDocumentBatchQueries.findNonCanceledByBrandOrderToken(session, brandOrderToken)
            assertThat(batches).isEmpty()
        }
    }

    @Test
    fun `rejects a batch whose shipments span multiple owners and writes nothing`() {
        val retailerToken = shippingRetailerSeeder.create()
        val otherBrandToken = shippingBrandSeeder.create()
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        val shipmentTokens = transactor.callPrimary { session ->
            val shipment1 = dbShipmentFactory.create(session = session)
            shipment1.setOwningEntity(brandToken)
            session.update(shipment1)
            val shipment2 = dbShipmentFactory.create(session = session)
            shipment2.setOwningEntity(otherBrandToken)
            session.update(shipment2)
            dbShipmentDocumentBatchFactory.create(
                session = session,
                brandOrderToken = brandOrderToken,
            )

            listOf(shipment1.token, shipment2.token)
        }

        assertThatThrownBy {
            cancelShipments(
                CancelShipmentsRpcRequest(
                    brandOrderToken = brandOrderToken.id,
                    shipmentTokens = shipmentTokens.map { it.id },
                ),
            )
        }.isBadRequest("Shipments must belong to a single owner to route, found 2")

        // Routing rejects before any write: shipments stay uncancelled and the document batch survives.
        transactor.callPrimaryReadOnly { session ->
            for (token in shipmentTokens) {
                assertThat(ShippingShipmentQueries.findByToken(session, token).cancelledAt).isNull()
            }
            assertThat(ShipmentDocumentBatchQueries.findNonCanceledByBrandOrderToken(session, brandOrderToken)).hasSize(1)
        }
    }

    @Test
    fun `rejects cancellation when any shipment has reached in-transit`() {
        val retailerToken = shippingRetailerSeeder.create()
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        val shipmentTokens = transactor.callPrimary { session ->
            val shipment1 = dbShipmentFactory.create(session = session)
            shipment1.setOwningEntity(brandToken)
            shipment1.state = ShipmentState.State.NEW
            session.update(shipment1)
            val shipment2 = dbShipmentFactory.create(session = session)
            shipment2.setOwningEntity(brandToken)
            shipment2.state = ShipmentState.State.IN_TRANSIT
            session.update(shipment2)

            listOf(shipment1.token, shipment2.token)
        }

        assertThatThrownBy {
            cancelShipments(
                CancelShipmentsRpcRequest(
                    brandOrderToken = brandOrderToken.id,
                    shipmentTokens = shipmentTokens.map { it.id },
                ),
            )
        }.isBadRequest("Shipment is in transit, cancellation is no longer allowed")

        transactor.callPrimaryReadOnly { session ->
            for (token in shipmentTokens) {
                assertThat(ShippingShipmentQueries.findByToken(session, token).cancelledAt).isNull()
            }
        }
        assertThat(jobPublisher.publishedJobs(CancelPickupsForCancelledShipmentsJob::class.java)).isEmpty()
    }

    @Test
    fun `cancels a shipment past in-transit that the carrier never scanned when the caller opts in`() {
        val retailerToken = shippingRetailerSeeder.create()
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(session = session)
            shipment.setOwningEntity(brandToken)
            shipment.state = ShipmentState.State.SHIPMENT_COSTS_FINALIZED
            session.update(shipment)

            shipment.token
        }

        cancelShipments(
            CancelShipmentsRpcRequest(
                brandOrderToken = brandOrderToken.id,
                shipmentTokens = listOf(shipmentToken.id),
                allowShipmentsThatNeverShipped = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, shipmentToken).cancelledAt)
                .isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `rejects a shipment that actually shipped even when the caller opts in`() {
        val retailerToken = shippingRetailerSeeder.create()
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(
                session = session,
                inTransitAt = clock.currentDateTime(),
            )
            shipment.setOwningEntity(brandToken)
            shipment.state = ShipmentState.State.SHIPMENT_COSTS_FINALIZED
            session.update(shipment)

            shipment.token
        }

        assertThatThrownBy {
            cancelShipments(
                CancelShipmentsRpcRequest(
                    brandOrderToken = brandOrderToken.id,
                    shipmentTokens = listOf(shipmentToken.id),
                    allowShipmentsThatNeverShipped = true,
                ),
            )
        }.isBadRequest("Shipment is in transit, cancellation is no longer allowed")

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, shipmentToken).cancelledAt).isNull()
        }
    }

    @Test
    fun `publishes a pickup cancellation job for the cancelled shipments`() {
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = brandToken,
        )
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = dbShipmentFactory.create(session = session)
            shipment.setOwningEntity(brandToken)
            shipment.state = ShipmentState.State.NEW
            session.update(shipment)

            shipment.token
        }

        cancelShipments(
            CancelShipmentsRpcRequest(
                brandOrderToken = brandOrderToken.id,
                shipmentTokens = listOf(shipmentToken.id),
            ),
        )

        assertThat(jobPublisher.publishedJobs(CancelPickupsForCancelledShipmentsJob::class.java)).containsExactly(
            CancelPickupsForCancelledShipmentsJob(
                brandOrderToken = brandOrderToken,
                shipmentTokens = listOf(shipmentToken),
            ),
        )
    }

    /**
     * Invokes the action inside a real Misk action scope (as a request would) so the
     * [com.faire.persistence.MigratingEntityRouter.route] call in
     * [CancelShipmentsRPCAction.CancelShipments] can resolve the action-scoped DatabaseSelector.
     */
    private fun cancelShipments(request: CancelShipmentsRpcRequest): CancelShipmentsRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.CancelShipments(request)
        }
}
