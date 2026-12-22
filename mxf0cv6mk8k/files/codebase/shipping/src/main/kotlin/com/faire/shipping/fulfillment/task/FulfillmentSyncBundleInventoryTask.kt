package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBundleInventoryJob
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/**
 * Scheduled task that publishes a bundle-inventory compute job for each FBF brand that has inventory sync enabled and
 * both the bundle-inventory compute toggle and the skip-bundles toggle on. Bundle availability is derived from each
 * bundle's components, since the vendor reports bundle stock as 0 and the main inventory sync skips bundles.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncBundleInventoryTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
    private val settings: Settings,
) : Task {

    override fun doWork() {
        val inventorySyncBrands =
            shipbobSyncSettingsResolver.brandsWithValidAuthAndSyncEnabled(setOf(FulfillmentConfigType.INVENTORY_SYNC))

        // Only compute bundle inventory for brands where the main 30-min inventory sync is also skipping bundle rows.
        // Without the skip flag the main sync still reports bundle stock as 0 and would zero out the value we compute
        // here, so the two paths must be enabled together.
        val bundleSyncBrands = inventorySyncBrands.filter {
            settings.get(it, FulfillmentSetting.ENABLE_FBF_BUNDLE_INVENTORY_SYNC_260622) &&
                settings.get(it, FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620)
        }

        if (bundleSyncBrands.isEmpty()) {
            return
        }

        jobPublisher.publishInBatch(bundleSyncBrands.map { FulfillmentSyncBundleInventoryJob(it) })

        logger.info(
            message = "Published bundle inventory sync jobs for FBF brands",
            metadata = mapOf("totalBrands" to bundleSyncBrands.size),
        )
    }
}
