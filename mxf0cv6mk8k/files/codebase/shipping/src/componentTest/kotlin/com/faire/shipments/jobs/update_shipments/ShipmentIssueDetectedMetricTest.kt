package com.faire.shipments.jobs.update_shipments

import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Shipment.TrackingStatus.RETURN_TO_SENDER
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status.return_to_sender
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.EASY_POST
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ShipmentTrackingUpdateEvent
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.IssueType
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.Labels
import com.faire.shipments.shipment_updates.ShipmentAdvancer
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val EASY_POST_SHIPMENT_ID = "shp_issue_metric_test"
private const val TRACKING_CODE = "TRACK_shp_issue_metric_test"

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentIssueDetectedMetricTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbMonolithReplicatedShipment::class,
                DbEasyPostShipment::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingRetailerViewById::class,
                DbShippingShipment::class,
                DbShippingShipmentView::class,
            ),
        )
        .build()

    private val clock = TestClock()
    private val env = FakeEnv()
    private val shipmentAdvancer = mockk<ShipmentAdvancer>(relaxed = true)
    private val shipmentOwnerRouter = mockk<ShipmentOwnerRouter>(relaxed = true)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `emits RETURN_TO_SENDER metric when return_to_sender status is processed`() {
        val returnedAt = clock.currentDateTime()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(
                session = session,
                easyPostShipmentId = EASY_POST_SHIPMENT_ID,
                trackingCode = TRACKING_CODE,
            ).token
        }

        handler().handle(
            ShipmentTrackingUpdateJob(
                event = ShipmentTrackingUpdateEvent(
                    shipmentToken = shipmentToken,
                    shipmentTrackingVendor = EASY_POST,
                    easyPostTracker = EasyPostTracker(
                        shipment_id = EASY_POST_SHIPMENT_ID,
                        status = return_to_sender,
                        tracking_details = listOf(
                            EasyPostTrackingDetail(
                                status = return_to_sender,
                                datetime = returnedAt.toString(),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThatMetric(ShipmentIssueDetectedMetric)
            .withLabels(Labels.ISSUE_TYPE withValue IssueType.RETURN_TO_SENDER)
            .hasCountOf(1)

        transactor.callPrimaryReadOnly { session ->
            val updated = ShippingShipmentQueries.findByToken(session, shipmentToken)
            with(updated) {
                assertThat(this.returnedAt).isEqualTo(returnedAt)
                assertThat(trackingStatus).isEqualTo(RETURN_TO_SENDER)
            }
        }
    }

    private fun handler(): ShippingShipmentTrackingUpdateJobHandler {
        return ShippingShipmentTrackingUpdateJobHandler(
            clock = clock,
            env = env,
            transactor = transactor,
            shipmentAdvancer = shipmentAdvancer,
            shipmentOwnerRouter = shipmentOwnerRouter,
            settings = mockk(relaxed = true),
        )
    }
}
