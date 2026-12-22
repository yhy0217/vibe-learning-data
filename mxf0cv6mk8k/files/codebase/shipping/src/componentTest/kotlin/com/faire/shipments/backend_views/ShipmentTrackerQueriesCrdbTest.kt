package com.faire.shipments.backend_views

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.persistence.load
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoAutoIncrementColumnsSuppression
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Exercises [ShipmentTrackerQueries] on CRDB with the shipping Goose migrations applied
 * (`db/migration/com/faire/shipping`), including case-insensitive tracking-code lookups via
 * [com.faire.persistence.CockroachDBRestrictions.caseInsensitiveExactEqual] and case-sensitive vendor ids.
 */
@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShipmentTrackerQueriesCrdbTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbShippingShipment::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbShipmentTracker::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbEasyPostShipment::class,
            ),
            ShipmentTrackerCrdbSchemaSuppressionsModule,
        )
        .build()

    private object ShipmentTrackerCrdbSchemaSuppressionsModule : KAbstractModule() {
        override fun configure() {
            bindSet<NoAutoIncrementColumnsSuppression> {
                toInstance(NoAutoIncrementColumnsSuppression("shipments_to_easy_post_shipments"))
            }
            bindSet<IndexesStartWithAllowedColumnTypesSuppression> {
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipment_trackers", "idx_updated_at"))
                toInstance(
                    IndexesStartWithAllowedColumnTypesSuppression("shipment_trackers", "idx_last_tracking_update"),
                )
                toInstance(
                    IndexesStartWithAllowedColumnTypesSuppression("shipment_documents", "idx_created_at__is_deleted"),
                )
                toInstance(
                    IndexesStartWithAllowedColumnTypesSuppression(
                        "fulfillment_credentials",
                        "idx_refresh_token_expires_at",
                    ),
                )
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_created_at"))
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_updated_at"))
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_delivered_at"))
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_cancelled_at"))
                toInstance(
                    IndexesStartWithAllowedColumnTypesSuppression(
                        "shipments",
                        "idx_easy_post_tracker_creation_failed_at",
                    ),
                )
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("task_runs", "idx_started_at"))
                toInstance(IndexesStartWithAllowedColumnTypesSuppression("task_runs", "idx_name_completed_at"))
            }
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `findShipmentTrackers matches mixed-case tracking codes on CRDB`() {
        val shipmentId = seedShipment()
        val trackerId = seedTracker(
            shipmentId = shipmentId,
            trackingCode = "AbC123xyz",
            vendorTrackerId = "trk_${Id.generate<DbShipmentTracker>().longValue()}",
            vendorShipmentId = "shp_${Id.generate<DbShipmentTracker>().longValue()}",
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.isCockroachDB()).isTrue()
            val shipmentRef = session.load<DbShippingShipment>(shipmentId)

            val byMixedCase = session.withoutIndexChecking {
                ShipmentTrackerQueries.findShipmentTrackers(
                    session = this,
                    dbShipment = shipmentRef,
                    carrier = ShipmentTrackingCarrier.UPS,
                    trackingCode = "abc123xyz",
                    now = clock.currentDateTime(),
                )
            }
            assertThat(byMixedCase.map { it.id }).containsExactly(trackerId)

            val byOriginalCase = session.withoutIndexChecking {
                ShipmentTrackerQueries.findShipmentTrackers(
                    session = this,
                    dbShipment = shipmentRef,
                    carrier = ShipmentTrackingCarrier.UPS,
                    trackingCode = "AbC123xyz",
                    now = clock.currentDateTime(),
                )
            }
            assertThat(byOriginalCase.map { it.id }).containsExactly(trackerId)
        }
    }

    @Test
    fun `vendor id lookups are case-sensitive on CRDB`() {
        val vendorTrackerId = "trk_mixedCase_${Id.generate<DbShipmentTracker>().longValue()}"
        val vendorShipmentId = "shp_mixedCase_${Id.generate<DbShipmentTracker>().longValue()}"
        val trackerId = seedTracker(
            shipmentId = seedShipment(),
            trackingCode = "TRACK1",
            vendorTrackerId = vendorTrackerId,
            vendorShipmentId = vendorShipmentId,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.isCockroachDB()).isTrue()

            assertThat(
                ShipmentTrackerQueries.findByVendorTrackerId(session, vendorTrackerId).map { it.id },
            ).containsExactly(trackerId)
            assertThat(
                ShipmentTrackerQueries.findByVendorTrackerId(session, vendorTrackerId.uppercase()),
            ).isEmpty()

            assertThat(
                ShipmentTrackerQueries.findByVendorShipmentId(session, vendorShipmentId).map { it.id },
            ).containsExactly(trackerId)
            assertThat(
                ShipmentTrackerQueries.findByVendorShipmentId(session, vendorShipmentId.uppercase()),
            ).isEmpty()
        }
    }

    private fun seedShipment(): Id<DbShippingShipment> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(session).id
        }
    }

    private fun seedTracker(
        shipmentId: Id<DbShippingShipment>,
        trackingCode: String,
        vendorTrackerId: String,
        vendorShipmentId: String,
    ): Id<DbShipmentTracker> {
        return transactor.callPrimary { session ->
            assertThat(session.isCockroachDB()).isTrue()

            val shipmentRef = session.load<DbShippingShipment>(shipmentId)
            val tracker = DbShipmentTracker().apply {
                id = Id.generate()
                this.trackingCode = trackingCode
                carrier = ShipmentTrackingCarrier.UPS
                vendor = ShipmentTrackingVendor.EASY_POST
                this.vendorTrackerId = vendorTrackerId
                this.vendorShipmentId = vendorShipmentId
                status = TrackingStatus.IN_TRANSIT
                shipment = shipmentRef
                ensureToken()
            }
            session.save(tracker)
            tracker.id
        }
    }
}
