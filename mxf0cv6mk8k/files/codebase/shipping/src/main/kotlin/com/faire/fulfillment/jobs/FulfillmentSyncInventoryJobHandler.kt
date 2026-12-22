package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentSyncSettingsQueries
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryJobHandler @Inject internal constructor(
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val inventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
    @CrdbDefaultCustom private val transactor: Transactor,
) : JobHandler<FulfillmentSyncInventoryJob> {

    override fun handle(job: FulfillmentSyncInventoryJob): JobRun {
        if (inventorySyncPauseStore.isPaused(job.brandToken)) {
            return JobRun.skip("Inventory sync is paused for ${job.brandToken}")
        }
        var pageIndex = 0

        // Fetch the brand's bundle inventory IDs once per cycle so we can filter them out of every page. The vendor
        // reports bundle stock as 0, so leaving them in would zero the Faire bundle option on each sync.
        val skipBundlesEnabled = settings.get(job.brandToken, FulfillmentSetting.ENABLE_FBF_SKIP_BUNDLE_INVENTORY_SYNC_260620)
        val bundleInventoryIdsToSkip = if (skipBundlesEnabled) {
            fetchBundleInventoryIds(job.brandToken)
        } else {
            setOf()
        }
        val hasPrepackSyncConfig = hasPrepackSyncConfig(job.brandToken)

        try {
            fulfillmentVendorClient.fetchVendorInventory(job.brandToken) { inventoryItems ->
                val itemsToSync = inventoryItems.filterNot { it.vendorInventoryId in bundleInventoryIdsToSkip }
                if (itemsToSync.isNotEmpty()) {
                    // Publishing a job as soon as we get a page of inventory items instead of collecting all the pages
                    // in memory and using publishInBatch, since brands can have very large catalogs
                    jobPublisher.publish(
                        FulfillmentSyncInventoryPageJob(
                            brandToken = job.brandToken,
                            vendorInventoryIds = itemsToSync.map { it.vendorInventoryId },
                            inventoryItems = itemsToSync,
                            pageIndex = pageIndex,
                            hasPrepackSyncConfig = hasPrepackSyncConfig,
                        ),
                    )
                    pageIndex++
                }
            }
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch inventory levels from ShipBob",
                CustomLogDetails.metadata("brandToken" to job.brandToken.id),
            )
            throw e
        }

        return JobRun.done()
    }

    private fun hasPrepackSyncConfig(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentSyncSettingsQueries.singleOrNullByBrandVendorAndConfigType(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PREPACK_SYNC,
            )?.enabled == true
        }
    }

    private fun fetchBundleInventoryIds(brandToken: Token<BRAND>): Set<String> {
        return try {
            fulfillmentVendorClient.fetchBundleVendorInventoryIds(brandToken)
        } catch (e: Exception) {
            // Fall back to today's behavior (sync everything) rather than blocking the whole inventory sync.
            logger.warn(
                e,
                "Failed to fetch bundle inventory IDs; not skipping bundles this cycle",
                CustomLogDetails.metadata("brandToken" to brandToken.id),
            )
            setOf()
        }
    }
}
