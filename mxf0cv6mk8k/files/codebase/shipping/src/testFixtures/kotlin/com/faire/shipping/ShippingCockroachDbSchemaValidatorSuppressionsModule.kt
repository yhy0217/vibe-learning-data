package com.faire.shipping

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression

/**
 * Suppressions for shipping's CRDB schema validators ([TestDb.CRDB] mode only). These indexes lead
 * with a timestamp column, which `IndexesStartWithAllowedColumnTypes` flags on CRDB — same pattern
 * as `TestBrandsCrdbModule`'s `idx_updated_at` suppression. The underlying tables are pre-existing
 * shipping schema, not something this test harness change can fix by renaming/reordering columns.
 */
internal object ShippingCockroachDbSchemaValidatorSuppressionsModule : KAbstractModule() {
    override fun configure() {
        bindSet<IndexesStartWithAllowedColumnTypesSuppression> {
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "fulfillment_credentials",
                    indexName = "idx_refresh_token_expires_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "shipment_documents",
                    indexName = "idx_created_at__is_deleted",
                ),
            )
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipment_trackers", "idx_last_tracking_update"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipment_trackers", "idx_updated_at"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_cancelled_at"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_created_at"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_delivered_at"))
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "shipments",
                    indexName = "idx_easy_post_tracker_creation_failed_at",
                ),
            )
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("shipments", "idx_updated_at"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("task_runs", "idx_name_completed_at"))
            toInstance(IndexesStartWithAllowedColumnTypesSuppression("task_runs", "idx_started_at"))
        }
    }
}
