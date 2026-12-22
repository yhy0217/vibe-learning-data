package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncOperation
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncVendorQuantity
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.LooseOptionMatch
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.PrepackMatch
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE))

@OperationalDoc(
    purpose = "Syncs ShipBob prepack and loose fallback inventory to Faire product options for a batch of products. " +
        "Published by FulfillmentSyncInventoryPageJobHandler when pack-* SKUs are encountered for a brand with PREPACK_SYNC enabled.",
    failureImpact = "Prepack product option inventory on Faire becomes stale until the next scheduled ShipBob inventory sync cycle.",
)
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncPrepackInventoryJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val catalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
    private val inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val inventorySyncApplier: FulfillmentInventorySyncApplier,
    private val inventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
    private val randoms: Randoms,
) : JobHandler<FulfillmentSyncPrepackInventoryJob> {

    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(FulfillmentSyncPrepackInventoryJobHandler::class)
    }

    override fun handle(job: FulfillmentSyncPrepackInventoryJob): JobRun {
        if (inventorySyncPauseStore.isPaused(job.brandToken)) {
            return JobRun.skip("Inventory sync is paused for ${job.brandToken}")
        }
        val distinctProductTokens = job.productTokens.distinct()
        if (distinctProductTokens.isEmpty()) {
            return JobRun.done()
        }

        val vendorMatchesByProduct = loadProductVendorMatchesByProduct(distinctProductTokens)
        if (vendorMatchesByProduct.isEmpty()) {
            return JobRun.done()
        }

        val nonDeletedProducts = catalogProductsFetcher.fetchNonDeletedByTokens(
            brandToken = job.brandToken,
            productTokens = vendorMatchesByProduct.keys,
        )
        val nonDeletedProductsByToken = nonDeletedProducts
            .mapNotNull { product -> product.token?.toToken<PRODUCT>()?.let { it to product } }
            .toMap()
        val activeMatchesByProduct = vendorMatchesByProduct.filterKeys { it in nonDeletedProductsByToken }
        if (activeMatchesByProduct.isEmpty()) {
            return JobRun.done()
        }

        val vendorInventoryIds = buildSet {
            for (matches in activeMatchesByProduct.values) {
                matches.prepackMatches.mapTo(this) { it.vendorInventoryId }
                matches.looseMatchesByOptionToken.values.mapTo(this) { it.vendorInventoryId }
            }
        }
        val inventoryItemByVendorInventoryId = try {
            fetchInventoryItemsByVendorInventoryId(job.brandToken, vendorInventoryIds)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }

        val vendorMatchTokens = buildSet {
            for (matches in activeMatchesByProduct.values) {
                matches.prepackMatches.mapTo(this) { it.vendorMatchToken }
                matches.looseMatchesByOptionToken.values.mapTo(this) { it.vendorMatchToken }
            }
        }
        val inFlightByVendorMatchToken = inventorySyncApplier.readInFlightCases(
            brandToken = job.brandToken,
            vendorMatchTokens = vendorMatchTokens,
        )

        val vendorQuantityByProduct = linkedMapOf<Token<PRODUCT>, List<FulfillmentSyncVendorQuantity>>()
        for ((productToken, matches) in activeMatchesByProduct) {
            val overlapResult = PrepackInventoryCalculator.filterOverlappingPrepacks(
                prepackMatches = matches.prepackMatches,
                inventoryItemByVendorInventoryId = inventoryItemByVendorInventoryId,
                inFlightByVendorMatchToken = inFlightByVendorMatchToken,
            )
            logOverlappingPrepacks(job.brandToken, productToken, overlapResult.skipped)
            if (overlapResult.valid.isEmpty()) {
                continue
            }

            vendorQuantityByProduct[productToken] = PrepackInventoryCalculator.calculateVendorQuantities(
                prepackMatches = overlapResult.valid,
                looseMatchesByOptionToken = matches.looseMatchesByOptionToken,
                inventoryItemByVendorInventoryId = inventoryItemByVendorInventoryId,
                inFlightByVendorMatchToken = inFlightByVendorMatchToken,
                unitMultiplier = nonDeletedProductsByToken[productToken]?.unitMultiplier ?: 1L,
            )
        }

        if (vendorQuantityByProduct.isEmpty()) {
            return JobRun.done()
        }

        inventorySyncApplier.apply(
            brandToken = job.brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = FulfillmentInventorySyncOperation.PREPACK_INVENTORY_SYNC,
            products = nonDeletedProducts,
            vendorQuantityByProduct = vendorQuantityByProduct,
            unitMultiplierOverride = 1L,
        )

        return JobRun.done()
    }

    private fun loadProductVendorMatchesByProduct(
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductVendorMatches> {
        return transactor.callReplicaReadOnly { session -> findProductVendorMatchesByProduct(session, productTokens) }
    }

    private fun findProductVendorMatchesByProduct(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductVendorMatches> {
        val dbMatches = FulfillmentProductVendorMatchesQueries.listByProductTokens(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productTokens = productTokens,
            includePrepacks = true,
        )
        return dbMatches
            .groupBy { it.productToken }
            .mapValues { (_, productDbMatches) ->
                val prepackMatches = productDbMatches.mapNotNull { dbMatch ->
                    val recipe = dbMatch.prepackRecipe ?: return@mapNotNull null
                    PrepackMatch(
                        vendorMatchToken = dbMatch.token,
                        vendorInventoryId = dbMatch.vendorInventoryId,
                        prepackRecipe = recipe,
                    )
                }
                val prepackOptionTokens = prepackMatches
                    .asSequence()
                    .flatMap { it.prepackRecipe.quantitiesByOption.keys.asSequence() }
                    .toSet()
                val looseMatchesByOptionToken = productDbMatches
                    .asSequence()
                    .filter { it.prepackRecipe == null }
                    .mapNotNull { dbMatch ->
                        val optionToken = dbMatch.productOptionToken
                            ?.takeIf { it in prepackOptionTokens }
                            ?: return@mapNotNull null
                        optionToken to LooseOptionMatch(
                            vendorMatchToken = dbMatch.token,
                            vendorInventoryId = dbMatch.vendorInventoryId,
                        )
                    }
                    .toMap()
                ProductVendorMatches(
                    prepackMatches = prepackMatches,
                    looseMatchesByOptionToken = looseMatchesByOptionToken,
                )
            }
            .filterValues { it.prepackMatches.isNotEmpty() }
    }

    private fun logOverlappingPrepacks(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        skippedPrepacks: List<PrepackMatch>,
    ) {
        if (skippedPrepacks.isEmpty()) {
            return
        }
        val overlappingOptionTokens = skippedPrepacks
            .flatMap { it.prepackRecipe.quantitiesByOption.keys }
            .groupingBy { it }
            .eachCount()
            .filterValues { count -> count > 1 }
            .keys
        slowLogger.warn(
            key = "prepack-inventory-sync-overlapping-prepacks",
            messageSupplier = { "Skipping conflicting prepacks that share product options during inventory sync" },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "productToken" to productToken.id,
                    "overlappingOptionTokens" to overlappingOptionTokens.joinToString(",") { it.id },
                    "conflictingVendorMatchTokens" to skippedPrepacks.joinToString(",") {
                        it.vendorMatchToken.id
                    },
                )
            },
        )
    }

    private fun fetchInventoryItemsByVendorInventoryId(
        brandToken: Token<BRAND>,
        vendorInventoryIds: Set<String>,
    ): Map<String, InventoryItem> {
        return vendorInventoryIds
            .asSequence()
            .chunked(FulfillmentVendorClient.PAGE_SIZE_DEFAULT)
            .flatMap { chunk ->
                fulfillmentVendorClient.fetchVendorInventoryByIds(
                    brandToken = brandToken,
                    inventoryIds = chunk,
                ).asSequence()
            }
            .associateBy { it.vendorInventoryId }
    }

    private data class ProductVendorMatches(
        val prepackMatches: List<PrepackMatch>,
        val looseMatchesByOptionToken: Map<Token<PRODUCT_OPTION>, LooseOptionMatch>,
    )
}
