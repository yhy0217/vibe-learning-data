package com.faire.shipping.fulfillment.task

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/**
 * Scheduled task that finds all FBF brands with valid credentials and publishes
 * inventory sync jobs for each brand.
 *
 * This task runs every 30 minutes to poll ShipBob for inventory counts and sync
 * them to the Catalogs service.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
) : Task {

    override fun doWork() {
        val brandTokensWithInventorySyncEnabled =
            shipbobSyncSettingsResolver.brandsWithValidAuthAndSyncEnabled(setOf(FulfillmentConfigType.INVENTORY_SYNC))

        if (brandTokensWithInventorySyncEnabled.isEmpty()) {
            return
        }

        jobPublisher.publishInBatch(brandTokensWithInventorySyncEnabled.map { FulfillmentSyncInventoryJob(it) })

        logger.info(
            message = "Published inventory sync jobs for FBF brands",
            metadata = mapOf("totalBrands" to brandTokensWithInventorySyncEnabled.size),
        )
    }
}
