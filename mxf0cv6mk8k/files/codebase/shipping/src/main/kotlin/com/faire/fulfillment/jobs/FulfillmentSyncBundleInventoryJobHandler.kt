package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBundleInventoryJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.BundleInventoryCalculator
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncOperation
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncVendorQuantity
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.VendorBundle
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncBundleInventoryJobHandler @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val catalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
    private val inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val inventorySyncApplier: FulfillmentInventorySyncApplier,
    private val inventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
    private val randoms: Randoms,
) : JobHandler<FulfillmentSyncBundleInventoryJob> {

    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(FulfillmentSyncBundleInventoryJobHandler::class)
    }

    override fun handle(job: FulfillmentSyncBundleInventoryJob): JobRun {
        if (inventorySyncPauseStore.isPaused(job.brandToken)) {
            return JobRun.skip("Inventory sync is paused for ${job.brandToken}")
        }
        val bundles = try {
            fulfillmentVendorClient.fetchBundleComponentInventory(job.brandToken)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            // Defer only the bundle work; the main inventory sync is unaffected.
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }

        if (bundles.isEmpty()) {
            return JobRun.done()
        }

        processBundles(job.brandToken, bundles)
        logger.info(
            message = "Processed bundle inventory sync",
            metadata = mapOf(
                "brandToken" to job.brandToken.id,
                "bundleCount" to bundles.size,
            ),
        )
        return JobRun.done()
    }

    private fun processBundles(brandToken: Token<BRAND>, bundles: List<VendorBundle>) {
        val bundleByVendorInventoryId = bundles.associateBy { it.bundleVendorInventoryId }
        val productVendorMatches = transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(
                session = session,
                vendorInventoryIds = bundleByVendorInventoryId.keys,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
        // A bundle is always a product option (never the product-level row), so require an option token.
        val matchesByProduct = productVendorMatches
            .filter { it.productOptionToken != null }
            .groupBy { it.productToken }
        if (matchesByProduct.isEmpty()) {
            return
        }

        val vendorQuantityByProduct = matchesByProduct.mapValues { (_, matches) ->
            matches.mapNotNull { match ->
                val optionToken = match.productOptionToken ?: return@mapNotNull null
                val bundle = bundleByVendorInventoryId[match.vendorInventoryId] ?: return@mapNotNull null
                FulfillmentSyncVendorQuantity(
                    optionToken = optionToken,
                    vendorOnHandQuantity = BundleInventoryCalculator.computeBundleOnHand(bundle.components, unitMultiplier = 1L),
                )
            }
        }

        // If a write fails we let it propagate so the job fails and SQS retries the whole brand; resetInventoryUnits is
        // idempotent, so re-writing the products that already succeeded is safe.
        inventorySyncApplier.apply(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = FulfillmentInventorySyncOperation.BUNDLE_INVENTORY_SYNC,
            products = catalogProductsFetcher.fetchNonDeletedByTokens(brandToken, matchesByProduct.keys),
            vendorQuantityByProduct = vendorQuantityByProduct,
        )
    }
}
