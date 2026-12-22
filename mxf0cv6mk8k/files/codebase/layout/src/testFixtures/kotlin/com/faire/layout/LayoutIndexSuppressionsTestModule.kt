package com.faire.layout

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.schema_validators.IndexesStartWithAllowedColumnTypesSuppression
import com.faire.persistence.schema_validators.NoRedundantIndexSuppression

object LayoutIndexSuppressionsTestModule : KAbstractModule() {
    override fun configure() {
        bindSet<NoRedundantIndexSuppression> {
            // Keep idx_brand_order_token during additive rollout of idx_brand_order_token__product_token;
            // remove this suppression if idx_brand_order_token is dropped in a separate follow-up after rollout.
            toInstance(
                NoRedundantIndexSuppression(
                    tableName = "order_items",
                    indexName = "idx_brand_order_token",
                ),
            )
        }
        bindSet<IndexesStartWithAllowedColumnTypesSuppression> {
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "brand_accounts",
                    indexName = "idx_brand_accounts_fd_adoption_incentive_completed_at",
                ),
            )
            toInstance(
                IndexesStartWithAllowedColumnTypesSuppression(
                    tableName = "flash_sales",
                    indexName = "idx_expire_at",
                ),
            )
        }
    }
}
