package com.faire.shipments

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoAutoIncrementColumnsSuppression

/**
 * Suppresses schema validation for structures that already exist in shipping's CRDB schema: indexes leading with a
 * timestamp column, and `shipments_to_easy_post_shipments.id`, which is generated. Component tests that apply the full
 * shipping migration set need these suppressions even when the table under test is unrelated, because the validators
 * run against the whole schema.
 */
object ShippingCrdbSchemaSuppressionsModule : KAbstractModule() {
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
