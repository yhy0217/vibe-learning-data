package com.faire.shipments.backend_views

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoAutoIncrementColumnsSuppression
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Exercises [MigratingShipmentViewQueries.findUpsShipmentByTrackingCode] and
 * [MigratingShipmentViewQueries.findByNormalizedTrackingCode] on CRDB with the shipping Goose
 * migrations applied (`db/migration/com/faire/shipping`). Does not use
 * [com.faire.persistence.ReadSession.withoutIndexChecking], so
 * [com.faire.persistence.CockroachUnindexedQueryChecker] stays active and fails the test if either
 * lookup falls back to a full table scan instead of using `idx_tracking_code_lower` /
 * `idx_normalized_tracking_code`.
 */
@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class MigratingShipmentViewQueriesCrdbTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbEasyPostShipment::class,
            ),
            TrackingCodeCrdbSchemaSuppressionsModule,
        )
        .build()

    private object TrackingCodeCrdbSchemaSuppressionsModule : KAbstractModule() {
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
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Test
    fun `findUpsShipmentByTrackingCode matches a mixed-case seeded tracking code queried in lowercase`() {
        val trackingCode = "AbC123xyz"
        val dbShipment = transactor.callPrimary { session ->
            assertThat(session.isCockroachDB()).isTrue()
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                provider = ShipmentCarrier.UPS,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.isCockroachDB()).isTrue()
            val found = MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(
                session = session,
                trackingCode = trackingCode.lowercase(),
                now = clock.currentDateTime(),
            )
            assertThat(found.map { it.token }).containsExactly(dbShipment.token)
        }
    }

    @Test
    fun `findUpsShipmentByTrackingCode matches a lowercase seeded tracking code queried in mixed case`() {
        val trackingCode = "abc123xyz"
        val dbShipment = transactor.callPrimary { session ->
            assertThat(session.isCockroachDB()).isTrue()
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                provider = ShipmentCarrier.UPS,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.isCockroachDB()).isTrue()
            val found = MigratingShipmentViewQueries.findUpsShipmentByTrackingCode(
                session = session,
                trackingCode = "AbC123XYZ",
                now = clock.currentDateTime(),
            )
            assertThat(found.map { it.token }).containsExactly(dbShipment.token)
        }
    }

    @Test
    fun `findByNormalizedTrackingCode matches a UPS display-format code against the stored code`() {
        val dbShipment = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "1ZVK78330315245358",
                provider = ShipmentCarrier.UPS,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.isCockroachDB()).isTrue()
            val found = MigratingShipmentViewQueries.findByNormalizedTrackingCode(
                session = session,
                trackingCode = "1Z VK7 833-03 1524 5358",
                now = clock.currentDateTime(),
            )
            assertThat(found.map { it.token }).containsExactly(dbShipment.token)
        }
    }

    /**
     * The column is declared with a case-insensitive collation precisely so the lookup does not
     * need a `lower()` wrapper that would take it off `idx_normalized_tracking_code`.
     */
    @Test
    fun `findByNormalizedTrackingCode matches case-insensitively`() {
        val dbShipment = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "1zvk78330315245358",
                provider = ShipmentCarrier.UPS,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val found = MigratingShipmentViewQueries.findByNormalizedTrackingCode(
                session = session,
                trackingCode = "1Z VK7 833 03 1524 5358",
                now = clock.currentDateTime(),
            )
            assertThat(found.map { it.token }).containsExactly(dbShipment.token)
        }
    }

    @Test
    fun `findByNormalizedTrackingCode ignores shipments on other carriers`() {
        transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                trackingCode = "1ZVK78330315245358",
                provider = ShipmentCarrier.FEDEX,
                trackingCodeUpdatedAt = clock.currentDateTime(),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val found = MigratingShipmentViewQueries.findByNormalizedTrackingCode(
                session = session,
                trackingCode = "1Z VK7 833 03 1524 5358",
                now = clock.currentDateTime(),
            )
            assertThat(found).isEmpty()
        }
    }
}
