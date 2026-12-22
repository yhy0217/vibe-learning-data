package com.faire.catalogs.pricing_parity.downrank.task

import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncCoordinator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Daily task scheduled at 4:00 PM America/New_York to reconcile pricing downrank signals into
 * catalogs persistence and `{env}.shared.pricing_downrank_products` according to
 * `PRICING_DOWNRANK_SYNC_MODE`.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SyncPricingDownrankProductsTask @Inject constructor(
    private val coordinator: PricingDownrankSyncCoordinator,
) : Task {
    override fun doWork() {
        coordinator.runDailySync()
    }
}
