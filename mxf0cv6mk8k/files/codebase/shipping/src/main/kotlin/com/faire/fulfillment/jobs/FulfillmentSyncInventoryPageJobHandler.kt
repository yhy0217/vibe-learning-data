package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInFlightCases
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncOperation
import com.faire.shipping.fulfillment.service.FulfillmentOnHandCasesCalculator
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncInventoryItem
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.fulfillment.service.PrepackSkuResolver
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PREPACK_INVENTORY_SYNC_BATCH_SIZE = 20

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryPageJobHandler @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val catalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
    private val inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val inventorySyncApplier: FulfillmentInventorySyncApplier,
    private val inventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
    private val jobPublisher: JobPublisher,
) : JobHandler<FulfillmentSyncInventoryPageJob> {

    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(FulfillmentSyncInventoryPageJobHandler::class)
    }

    override fun handle(job: FulfillmentSyncInventoryPageJob): JobRun {
        if (inventorySyncPauseStore.isPaused(job.brandToken)) {
            return JobRun.skip("Inventory sync is paused for ${job.brandToken}")
        }
        val vendorInventoryIds = job.vendorInventoryIds ?: job.inventoryItems?.map { it.vendorInventoryId } ?: listOf()
        val productVendorMatches = findProductVendorMatches(vendorInventoryIds)
        val vendorMatchTokens = productVendorMatches.map { it.token }
        val inFlightCasesByMatchToken = inventorySyncApplier.readInFlightCases(
            brandToken = job.brandToken,
            vendorMatchTokens = vendorMatchTokens,
        )
        val shadowInFlightCasesByMatchToken = if (inFlightCasesByMatchToken == null) {
            try {
                inventorySyncApplier.readShadowInFlightCases(vendorMatchTokens)
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to read shadow in-flight cases",
                    CustomLogDetails.metadata("brandToken" to job.brandToken.id),
                )
                null
            }
        } else {
            null
        }
        val fetchedItems = fetchInventoryItems(job, vendorInventoryIds)
        val (packItems, nonPackItems) = fetchedItems.partition { PrepackSkuResolver.isPackSku(it.sku) }
        val skippedPackItemCount = packItems.size
        val matchedSyncInventoryItems = toSyncInventoryItems(
            inventoryItems = nonPackItems,
            productVendorMatches = productVendorMatches,
        )
        val filterResult = filterActivePrepackOptions(
            job = job,
            syncInventoryItems = matchedSyncInventoryItems,
        )
        processInventoryPage(job.brandToken, filterResult.itemsToSync, inFlightCasesByMatchToken)
        if (shadowInFlightCasesByMatchToken != null) {
            try {
                logShadowInFlightMismatches(job.brandToken, filterResult.itemsToSync, shadowInFlightCasesByMatchToken)
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to log shadow in-flight inventory sync mismatches",
                    CustomLogDetails.metadata("brandToken" to job.brandToken.id),
                )
            }
        }

        val packProductTokens = resolvePackProductTokens(
            hasPrepackSyncConfig = job.hasPrepackSyncConfig,
            packItems = packItems,
            productVendorMatches = productVendorMatches,
        )
        if (packProductTokens.isNotEmpty()) {
            jobPublisher.publishInBatch(
                packProductTokens.chunked(PREPACK_INVENTORY_SYNC_BATCH_SIZE).map { productTokenBatch ->
                    FulfillmentSyncPrepackInventoryJob(
                        brandToken = job.brandToken,
                        productTokens = productTokenBatch,
                    )
                },
            )
        }

        val unmatchedItemCount = nonPackItems.size - matchedSyncInventoryItems.size
        val metadata = mapOf(LogMetadataKeys.BRAND_TOKEN to job.brandToken.id) + CustomLogDetails.metadata(
            "pageIndex" to job.pageIndex,
            "itemCount" to (job.vendorInventoryIds ?: job.inventoryItems)!!.size,
            "unmatchedItemCount" to unmatchedItemCount,
            "skippedPackItemCount" to skippedPackItemCount,
            "skippedPrepackOptionCount" to filterResult.skippedPrepackItems.size,
        )
        logger.info(
            message = "Processed inventory sync page",
            metadata = metadata + inFlightFormulaMetadata(filterResult.itemsToSync, inFlightCasesByMatchToken),
        )
        if (unmatchedItemCount > 0) {
            logger.warn(message = "Unmatched vendorInventoryIds during inventory sync", metadata = metadata)
        }

        return JobRun.done()
    }

    // TODO: Remove this shadow logging once we build confidence in the in-flight formula.
    private fun logShadowInFlightMismatches(
        brandToken: Token<BRAND>,
        syncInventoryItems: List<FulfillmentSyncInventoryItem>,
        shadowInFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>,
    ) {
        for (item in syncInventoryItems) {
            val fulfillableCases = item.inventoryItem.fulfillableQuantity ?: continue
            val rawOnHandCases = item.inventoryItem.onHandQuantity
            val inFlightCases = item.inFlightCases(shadowInFlightCasesByMatchToken)
            val shadowOnHandCases = FulfillmentOnHandCasesCalculator.onHandCases(item.inventoryItem, inFlightCases)
            if (shadowOnHandCases != rawOnHandCases) {
                logger.info(
                    message = "Shadow in-flight inventory sync mismatch",
                    metadata = CustomLogDetails.metadata(
                        "brandToken" to brandToken.id,
                        "productOptionToken" to item.optionToken.id,
                        "vendorInventoryId" to item.inventoryItem.vendorInventoryId,
                        "rawOnHandCases" to rawOnHandCases,
                        "shadowOnHandCases" to shadowOnHandCases,
                        "fulfillableCases" to fulfillableCases,
                        "exceptionCases" to (item.inventoryItem.exceptionQuantity ?: 0L),
                        "normalInFlightCases" to inFlightCases.normalCases,
                        "exceptionInFlightCases" to inFlightCases.exceptionCases,
                        "delta" to (shadowOnHandCases - rawOnHandCases),
                    ),
                )
            }
        }
    }

    // TODO: Remove these in-flight fields from the page log once the in-flight formula is validated and
    //  ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117 is rolled out.
    private fun inFlightFormulaMetadata(
        syncInventoryItems: List<FulfillmentSyncInventoryItem>,
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ): Map<String, Any> {
        if (inFlightCasesByMatchToken == null) {
            return CustomLogDetails.metadata("inFlightFormulaEnabled" to false)
        }
        return CustomLogDetails.metadata(
            "inFlightFormulaEnabled" to true,
            "matchedItemsWithInFlightCount" to syncInventoryItems.count { item ->
                item.inFlightCases(inFlightCasesByMatchToken).totalCases > 0L
            },
            "matchedTotalOnHandCasesDelta" to syncInventoryItems.sumOf { item ->
                val inFlightCases = item.inFlightCases(inFlightCasesByMatchToken)
                FulfillmentOnHandCasesCalculator.onHandCases(item.inventoryItem, inFlightCases) -
                    item.inventoryItem.onHandQuantity
            },
        )
    }

    private fun fetchInventoryItems(
        job: FulfillmentSyncInventoryPageJob,
        vendorInventoryIds: List<String>,
    ): List<InventoryItem> {
        // We need to refetch the latest values for these inventory ids, because jobs can process out of order due to a variety
        // of reasons. If this job processes after a later job for the same product, we would overwrite stale data.
        return try {
            fulfillmentVendorClient.fetchVendorInventoryByIds(
                brandToken = job.brandToken,
                inventoryIds = vendorInventoryIds,
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch inventory levels by IDs from ShipBob",
                mapOf(LogMetadataKeys.BRAND_TOKEN to job.brandToken.id) + CustomLogDetails.metadata(
                    "inventoryIdCount" to (job.vendorInventoryIds ?: job.inventoryItems)?.size.toString(),
                ),
            )
            throw e
        }
    }

    private fun findProductVendorMatches(vendorInventoryIds: List<String>): List<ProductVendorMatch> {
        if (vendorInventoryIds.isEmpty()) {
            return listOf()
        }
        return transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(
                session = session,
                vendorInventoryIds = vendorInventoryIds.toSet(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
    }

    private fun resolvePackProductTokens(
        hasPrepackSyncConfig: Boolean,
        packItems: List<InventoryItem>,
        productVendorMatches: List<ProductVendorMatch>,
    ): List<Token<PRODUCT>> {
        if (!hasPrepackSyncConfig || packItems.isEmpty()) {
            return listOf()
        }
        val prepackMatchByVendorInventoryId = productVendorMatches
            .asSequence()
            .filter { it.productOptionToken == null && it.prepackRecipe != null }
            .associateBy { it.vendorInventoryId }
        return packItems
            .mapNotNull { prepackMatchByVendorInventoryId[it.vendorInventoryId]?.productToken }
            .distinct()
    }

    private fun toSyncInventoryItems(
        inventoryItems: List<InventoryItem>,
        productVendorMatches: List<ProductVendorMatch>,
    ): List<FulfillmentSyncInventoryItem> {
        val productMatchByVendorInventoryId = productVendorMatches.associateBy { it.vendorInventoryId }

        return inventoryItems.mapNotNull { inventoryItem ->
            val productMatch = productMatchByVendorInventoryId[inventoryItem.vendorInventoryId]
                ?: return@mapNotNull null
            FulfillmentSyncInventoryItem(
                productToken = productMatch.productToken,
                optionToken = productMatch.productOptionToken ?: return@mapNotNull null,
                vendorMatchToken = productMatch.token,
                inventoryItem = inventoryItem,
            )
        }
    }

    private fun filterActivePrepackOptions(
        job: FulfillmentSyncInventoryPageJob,
        syncInventoryItems: List<FulfillmentSyncInventoryItem>,
    ): PrepackFilterResult {
        if (!job.hasPrepackSyncConfig || syncInventoryItems.isEmpty()) {
            return PrepackFilterResult(
                skippedPrepackItems = listOf(),
                itemsToSync = syncInventoryItems,
            )
        }

        val productTokens = syncInventoryItems.mapToSet { it.productToken }
        val prepackOptionTokens = findActivePrepackOptionTokens(productTokens = productTokens)
        if (prepackOptionTokens.isEmpty()) {
            return PrepackFilterResult(
                skippedPrepackItems = listOf(),
                itemsToSync = syncInventoryItems,
            )
        }

        val (skippedPrepackItems, itemsToSync) = syncInventoryItems.partition { it.optionToken in prepackOptionTokens }
        return PrepackFilterResult(
            skippedPrepackItems = skippedPrepackItems,
            itemsToSync = itemsToSync,
        )
    }

    private fun findActivePrepackOptionTokens(
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT_OPTION>> {
        return transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = productTokens,
            )
                .mapNotNull { it.prepackRecipe }
                .flatMapTo(mutableSetOf()) { it.quantitiesByOption.keys }
        }
    }

    private fun processInventoryPage(
        brandToken: Token<BRAND>,
        syncInventoryItems: List<FulfillmentSyncInventoryItem>,
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ) {
        if (syncInventoryItems.isEmpty()) {
            return
        }

        // 3. Fetch non-deleted products from Catalogs to derive unit multipliers and valid option tokens
        val nonDeletedProducts = catalogProductsFetcher.fetchNonDeletedByTokens(
            brandToken = brandToken,
            productTokens = syncInventoryItems.mapToSet { it.productToken },
        )

        inventorySyncApplier.syncInventoryItems(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = FulfillmentInventorySyncOperation.INVENTORY_SYNC,
            products = nonDeletedProducts,
            inventoryItems = syncInventoryItems,
            inFlightCasesByMatchToken = inFlightCasesByMatchToken,
        )
    }
    private data class PrepackFilterResult(
        val skippedPrepackItems: List<FulfillmentSyncInventoryItem>,
        val itemsToSync: List<FulfillmentSyncInventoryItem>,
    )
}
