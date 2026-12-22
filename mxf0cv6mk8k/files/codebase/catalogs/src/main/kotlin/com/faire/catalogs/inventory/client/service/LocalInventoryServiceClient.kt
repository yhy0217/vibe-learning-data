package com.faire.catalogs.inventory.client.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.metrics.BrandInventoryResetBatchSizeBucket
import com.faire.catalogs.inventory.metrics.BrandInventoryResetBatchSizeMetric
import com.faire.catalogs.inventory.metrics.BrandInventoryResetDurationMetric
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.inventory.service.ProductInventoryReset
import com.faire.catalogs.inventory.service.ProductOptionInventoryAdjustment
import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.ResetProductInventoryJob
import com.faire.catalogs.products.inventory.toData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.OwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.product.ProductOwnershipChecker
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.InventoryLocation
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.INVENTORY)

private const val ADJUST_INVENTORY_OPERATION = "ADJUST_INVENTORY"

/**
 * How many product options [LocalInventoryServiceClient.resetInventoryUnitsForBrand] applies per transaction.
 *
 * Callers are capped at 1000 variations per request, and each option dirties the on-hand row, the available
 * row `replicateInventoryComponents()` derives from it, and the committed row when one is set — so an
 * unchunked batch would hold up to ~3000 write intents for the life of a single transaction, and a
 * serialization conflict anywhere in it would redo the whole thing (`callPrimary` retries twice by default).
 * Chunking bounds both: the intents held at once and the work a retry repeats.
 *
 * The chunk size matches [Transactor]'s own default. Even at the 1000-option cap this is 10 transactions
 * against the 300 the per-product loop this RPC replaces would have issued.
 */
private const val OPTIONS_PER_RESET_TRANSACTION = 100

/**
 * Provides an implementation of [InventoryServiceClient] that acts on local data via [InventoryServiceRouter].
 */
@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class LocalInventoryServiceClient @Inject constructor(
    private val transactor: Transactor,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val jobPublisher: JobPublisher,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val inventoryServiceRouter: InventoryServiceRouter,
    private val productOptionReferenceFetcher: InventoryProductOptionReferenceFetcher,
    private val owningBrandCache: OwningBrandCache,
    private val inventoryQuantityReader: InventoryQuantityReader,
    private val inventoryLocationReader: InventoryLocationReader,
    private val catalogsDatabase: CatalogsDatabase,
    caffeineProvider: CaffeineProvider,
) : InventoryServiceClient {
    private val adjustInventoryIdempotencyCache = caffeineProvider.idempotenceCache("AdjustInventory")

    override fun adjustInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        throwErrorIfInTransaction()

        val hasPerAdjustmentLocations = adjustments.any { it.inventoryLocationToken != null }
        if (hasPerAdjustmentLocations) {
            requirePerAdjustmentLocationsValid(adjustments, inventoryLocationToken)
        }

        adjustInventoryIdempotencyCache.enforceIdempotence(idempotenceToken) {
            requireOptionsBelongToProduct(productToken, adjustments.mapToSet { it.productOptionToken })

            transactor.callPrimary { session ->
                val claimedRows = catalogsDatabase.inventoryOperationIdempotencyKeyQueries.recordIfAbsent(
                    operation = ADJUST_INVENTORY_OPERATION,
                    idempotenceToken = idempotenceToken,
                ).value
                if (claimedRows == 0L) {
                    logger.info(
                        "Skipped already applied inventory adjustment",
                        mapOf("idempotenceToken" to idempotenceToken),
                    )
                    return@callPrimary
                }

                inventoryServiceRouter.lockForWrite(
                    session = session,
                    productOptionTokens = adjustments.mapToSet { it.productOptionToken },
                )
                val brandToken = owningBrandCache.getOwningBrand(productToken)
                val adjustmentsByLocation = if (hasPerAdjustmentLocations) {
                    adjustments
                        .groupBy { checkNotNull(it.inventoryLocationToken) }
                        .toSortedMap(compareBy { it.id })
                } else {
                    val locationToken = InventoryWriteLocationResolver.resolve(
                        session = session,
                        brandToken = brandToken,
                        requestedInventoryLocationToken = inventoryLocationToken,
                    )
                    mapOf(locationToken to adjustments)
                }

                for ((locationToken, adjustmentsAtLocation) in adjustmentsByLocation) {
                    applyAtLocation(
                        session = session,
                        productToken = productToken,
                        inventoryLocationToken = locationToken,
                        adjustments = adjustmentsAtLocation,
                        changeSource = changeSource,
                    )
                }

                session.flushToEnsureInventoryValuesAreImmediatelyAccessibleWithinTransaction()
            }
        }
    }

    private fun requirePerAdjustmentLocationsValid(
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        requestInventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        requireRequest(requestInventoryLocationToken == null) {
            "Set inventoryLocationToken on the request or on each adjustment, not both"
        }
        requireRequest(adjustments.all { it.inventoryLocationToken != null }) {
            "Every adjustment must set inventoryLocationToken when any adjustment sets one"
        }

        val duplicateKeys = adjustments
            .groupingBy { it.productOptionToken to checkNotNull(it.inventoryLocationToken) }
            .eachCount()
            .filterValues { it > 1 }
            .keys
        requireRequest(duplicateKeys.isEmpty()) {
            "Each product option and location pair may appear once, duplicated: " +
                duplicateKeys.joinToString { (optionToken, locationToken) -> "${optionToken.id}@${locationToken.id}" }
        }
    }

    private fun applyAtLocation(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
    ) {
        inventoryServiceRouter.adjustOnHandUnits(
            session = session,
            productToken = productToken,
            adjustments = adjustments.mapNotNull { adjustment ->
                adjustment.onHandAdjustment?.let { ProductOptionInventoryAdjustment(adjustment.productOptionToken, it) }
            },
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
        inventoryServiceRouter.adjustCommittedUnits(
            session = session,
            productToken = productToken,
            adjustments = adjustments.mapNotNull { adjustment ->
                adjustment.committedAdjustment?.let {
                    ProductOptionInventoryAdjustment(adjustment.productOptionToken, it)
                }
            },
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    /**
     * Reads committed units through [InventoryQuantityReader], which follows the owning brand's migration
     * phase to the committed values that phase treats as the source of truth — the same values
     * [adjustInventoryUnits] applies adjustments to — so a caller computing a delta against this value is
     * not looking at a row that has stopped changing.
     *
     * @throws com.faire.api.NotFoundException if a product option does not exist.
     */
    override fun getCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            inventoryQuantityReader.getQuantitiesInSession(session, productOptionTokens)
                .mapValues { (_, quantities) -> quantities.committed }
        }
    }

    override fun getLocationCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<INVENTORY_LOCATION>, Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            ProductOptionLocationCommittedInventoryUnitQueries.findByProductOptionTokens(session, productOptionTokens)
                .groupBy(
                    keySelector = { it.inventoryLocationToken },
                    valueTransform = { it.productOptionToken to it.committedUnits },
                )
                .mapValues { (_, committedUnitsByProductOptionToken) -> committedUnitsByProductOptionToken.toMap() }
        }
    }

    fun getBrandLocationTokens(productOptionTokens: Set<Token<PRODUCT_OPTION>>): Set<Token<INVENTORY_LOCATION>> {
        val brandTokensByOption = owningBrandCache.getOwningBrandForOptions(productOptionTokens)
        val missingOptionToken = productOptionTokens.firstOrNull { it !in brandTokensByOption }
        if (missingOptionToken != null) {
            throw notFound(entityToken = missingOptionToken, message = "Product option does not exist")
        }

        return transactor.callPrimaryReadOnly { session ->
            InventoryLocationQueries.findByBrandTokens(session, brandTokensByOption.values.toSet())
                .filter { it.managedBy == InventoryLocationManagedBy.BRAND }
                .mapToSet { it.token }
        }
    }

    override fun getInventoryLocations(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocation.ManagedBy?,
    ): List<InventoryLocation> {
        return transactor.callPrimaryReadOnly { session ->
            inventoryLocationReader.getInventoryLocationsInSession(
                session = session,
                brandToken = brandToken,
                managedBy = managedBy?.toData(),
            )
        }
    }

    private fun requireOptionsBelongToProduct(
        productToken: Token<PRODUCT>,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        requireAuth(productOwnershipChecker.optionsBelongToProduct(productToken, optionTokens))
    }

    private val resetInventoryIdempotencyCache = caffeineProvider.idempotenceCache("ResetInventory")

    override fun resetInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        throwErrorIfInTransaction()

        resetInventoryIdempotencyCache.enforceIdempotence(idempotenceToken) {
            val optionKeys = quantities.mapToSet { it.productOptionToken }
            requireOptionsBelongToProduct(productToken, optionKeys)

            val onHandInventoryQuantities = quantities.filter { it.onHandQuantity != null }
            val committedInventoryQuantities = quantities.filter { it.committedQuantity != null }

            transactor.callPrimary { session ->
                inventoryServiceRouter.lockForWrite(
                    session = session,
                    productOptionTokens = optionKeys,
                )
                val locationToken = InventoryWriteLocationResolver.resolve(
                    session = session,
                    brandToken = owningBrandCache.getOwningBrand(productToken),
                    requestedInventoryLocationToken = inventoryLocationToken,
                )
                inventoryServiceRouter.resetOnHandUnits(
                    session = session,
                    productToken = productToken,
                    quantitiesByProductOptionToken = onHandInventoryQuantities.associate { optionQuantity ->
                        optionQuantity.productOptionToken to checkNotNull(optionQuantity.onHandQuantity)
                    },
                    changeSource = changeSource,
                    inventoryLocationToken = locationToken,
                )
                inventoryServiceRouter.resetCommittedUnits(
                    session = session,
                    productToken = productToken,
                    quantitiesByProductOptionToken = committedInventoryQuantities.associate { optionQuantity ->
                        optionQuantity.productOptionToken to checkNotNull(optionQuantity.committedQuantity)
                    },
                    changeSource = changeSource,
                    inventoryLocationToken = locationToken,
                )

                session.flushToEnsureInventoryValuesAreImmediatelyAccessibleWithinTransaction()
            }
        }
    }

    /**
     * Brand-scoped counterpart to [resetInventoryUnits]: [quantities] may cover options spanning any number
     * of products, as long as they all belong to the same brand. That brand is derived from the options
     * rather than passed in — see [requireOptionsShareOneBrand].
     *
     * Product option tokens are globally unique and the underlying writes are already keyed by option token
     * rather than by product, so the only thing [resetInventoryUnits] gains from its `productToken` is the
     * ownership check. Dropping to a single-brand check instead lets a handful of transactions update the
     * same rows that N per-product calls would have.
     *
     * ### Failure semantics
     *
     * The brand check is all-or-nothing: it runs over the whole batch before any transaction opens, so a
     * batch spanning two brands leaves every option untouched.
     *
     * Application is *not* atomic. The batch commits in chunks of [OPTIONS_PER_RESET_TRANSACTION], so a
     * failure partway through — a serialization conflict that exhausts its retries, or an option with no
     * inventory row — leaves earlier chunks applied. That is deliberate. Every update here is an absolute set
     * rather than a delta, so retrying the whole batch converges on the same state regardless of how much of
     * it already landed, and [resetInventoryIdempotencyCache] only records the token once the batch has
     * fully succeeded, so the caller is free to retry. The alternative — one transaction holding every write
     * intent in the batch — trades that for a contention profile that gets worse the more the RPC succeeds at
     * its purpose.
     *
     * Shares [resetInventoryIdempotencyCache] with [resetInventoryUnits]: both reset the same rows, so a
     * token replayed across either entry point should be a no-op.
     *
     * ### Known gap
     *
     * An option with no inventory row surfaces as a 500, not a 404 naming the option: [InventoryServiceRouter]
     * resolves rows with `Map.getValue`, which throws [NoSuchElementException]. That is pre-existing and
     * shared with [resetInventoryUnits] and [adjustInventoryUnits], so it is not specific to this path — but
     * it is worse here, because a batch runs to [OPTIONS_PER_RESET_TRANSACTION] options per chunk and the
     * caller is given nothing to identify which one failed.
     */
    fun resetInventoryUnitsForBrand(
        idempotenceToken: String,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource? = null,
    ): Unit = productChangeSourceContext.withChangeSource(changeSource) {
        throwErrorIfInTransaction()

        resetInventoryIdempotencyCache.enforceIdempotence(idempotenceToken) {
            val brandToken = requireOptionsShareOneBrand(quantities.mapToSet { it.productOptionToken })

            BrandInventoryResetBatchSizeMetric.record(quantities.size)

            BrandInventoryResetDurationMetric.trackExecutionTime(
                listOf(
                    BrandInventoryResetDurationMetric.Labels.BATCH_SIZE_BUCKET withValue
                        BrandInventoryResetBatchSizeBucket.forBatchSize(quantities.size),
                ),
            ) {
                transactor.runBulkOnChunkedList(
                    inputList = quantities,
                    chunkSize = OPTIONS_PER_RESET_TRANSACTION,
                ) { session, chunk ->
                    resetChunkThroughRouter(session, brandToken, chunk, changeSource)

                    session.flushToEnsureInventoryValuesAreImmediatelyAccessibleWithinTransaction()
                }
            }
        }
    }

    /**
     * Writes one chunk through [InventoryServiceRouter] as a single brand-scoped reset, so the router resolves
     * the migration phase, the brand's inventory location, and dual-write seeding once per chunk rather than
     * once per product.
     */
    private fun resetChunkThroughRouter(
        session: WriteSession,
        brandToken: Token<BRAND>,
        chunk: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
    ) {
        val optionsByToken = productOptionReferenceFetcher.findByTokensAndAssociate(
            session = session,
            tokens = chunk.mapToSet { it.productOptionToken },
        )

        val resets = chunk
            .groupBy { optionQuantity ->
                optionsByToken.productTokenOrThrowMissing(optionQuantity.productOptionToken)
            }
            .map { (productToken, productQuantities) ->
                ProductInventoryReset(
                    productToken = productToken,
                    onHandQuantitiesByProductOptionToken = productQuantities
                        .mapNotNull { quantity ->
                            quantity.onHandQuantity?.let { quantity.productOptionToken to it }
                        }
                        .toMap(),
                    committedQuantitiesByProductOptionToken = productQuantities
                        .mapNotNull { quantity ->
                            quantity.committedQuantity?.let { quantity.productOptionToken to it }
                        }
                        .toMap(),
                )
            }

        inventoryServiceRouter.resetUnitsForBrand(
            session = session,
            brandToken = brandToken,
            resets = resets,
            changeSource = changeSource,
        )
    }

    /**
     * Returns the brand that owns every option in the batch, derived from the options themselves, as
     * [InventoryServiceRouter] does. Rejects options that don't exist and batches that span more than one brand.
     *
     * It does not check that the caller may act for that brand. Callers do that, e.g. the brand-authenticated
     * session on the External API path.
     */
    private fun requireOptionsShareOneBrand(optionTokens: Set<Token<PRODUCT_OPTION>>): Token<BRAND> {
        val brandsByOption = owningBrandCache.getOwningBrandForOptions(optionTokens)

        // Sorted so the message is stable: both collections are sets, and an unordered join makes the error
        // text vary run to run, which is untestable and unhelpful in a log.
        val unresolved = (optionTokens - brandsByOption.keys).map { it.id }.sorted()
        requireRequest(unresolved.isEmpty()) {
            "No product option exists for ${unresolved.joinToString()}"
        }

        val brands = brandsByOption.values.toSet()
        requireRequest(brands.size == 1) {
            "All product options must belong to the same brand"
        }
        return brands.single()
    }

    /**
     * `Map.getValue` would throw [NoSuchElementException] here, surfacing as a 500 naming nothing. A chunk
     * runs to [OPTIONS_PER_RESET_TRANSACTION] options, so the caller needs to be told which one is missing.
     *
     * Returns the product token rather than the option itself: `MustHaveTypedSessionWithDbEntity` requires a
     * function returning a `DbEntity` to take a `WriteSession` first, and the caller only needs the token.
     */
    private fun Map<Token<PRODUCT_OPTION>, InventoryProductOptionRef>.productTokenOrThrowMissing(
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Token<PRODUCT> {
        val productOption = this[productOptionToken] ?: throw notFound(
            entityToken = productOptionToken,
            message = "No product option exists for ${productOptionToken.id}",
        )
        return productOption.productToken
    }

    override fun resetInventoryUnitsAsync(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        jobPublisher.publish(
            ResetProductInventoryJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                quantities = quantities,
                changeSource = changeSource,
                inventoryLocationToken = inventoryLocationToken,
            ),
        )
    }

    /**
     * We need an extra session flush here so that changes made to the available inventory entity are
     * flushed and written early. If a read occurs before the transaction is committed, the correct values
     * may be missed depending on when hibernate decides to flush itself.
     *
     * See [FD-182576](https://fairewholesale.atlassian.net/browse/FD-182576)
     */
    private fun WriteSession.flushToEnsureInventoryValuesAreImmediatelyAccessibleWithinTransaction() {
        flush()
    }

    private fun CaffeineProvider.idempotenceCache(name: String): LoadingCache<String, Boolean> {
        return getWithRedisCaching<String, Boolean>(
            expireAfter = Duration.ofDays(1L),
            cacheName = "LocalProductOptionInventoryClient.$name.idempotenceCache",
            valueTypeLiteral = typeLiteral<Boolean>(),
            batchLoadFunction = { it.associateWith { false } },
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.INVENTORY,
        )
    }

    private inline fun LoadingCache<String, Boolean>.enforceIdempotence(idempotenceToken: String, block: () -> Unit) {
        if (get(idempotenceToken) == true) {
            logger.warn(RuntimeException(), "Attempted to update '$idempotenceToken' more than once")
            return
        }

        block()

        runCatching { put(idempotenceToken, true) }
            .onFailure { logger.warn(it, "Failed to write idempotence key", mapOf("idempotenceToken" to idempotenceToken)) }
    }

    private fun throwErrorIfInTransaction() {
        check(!transactor.inTransaction()) { "This will become an RPC, do not call it inside a transaction" }
    }
}
