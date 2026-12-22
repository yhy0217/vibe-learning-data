package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import com.faire.products.inventory.InventoryQuantity
import com.faire.retailers.internal_service.InternalUpdateInventoryLevelsRequest.InternalProductOptionInventory
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION
import com.faire.shop_integration.faire.brand.sync.inventory.InventoryPushDeduplicator.PotentialInventoryPush
import com.faire.shop_integration.faire.brand.sync.inventory.SyncedPosLocationResolver.SelectedLocation
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.persistence.ShopIntegrationDatabase
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.INVENTORY_LEVEL
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PUSH
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries.PusherPaginationCursor
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.ProductOptionExternalIdAndUpdatedAt
import com.faire.shop_integration.util.toJavaInstant
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

private const val EXTERNAL_OPTION_ID_CHUNK_SIZE = 50

@Singleton
internal class FaireInventoryUpdater @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val gson: Gson,
    private val brandLinkScoping: BrandLinkScoping,
    private val metricsClient: MetricsClient,
    private val settings: Settings,
    private val catalogsInventoryClient: CatalogsInventoryRPCServiceClient,
    private val shopifyCaseSizeResolver: ShopifyProductCaseSizeResolver,
    private val shopifyInventoryUnitsResolver: ShopifyInventoryUnitsResolver,
    private val shopIntegrationDatabaseProvider: Provider<ShopIntegrationDatabase>,
    private val inventoryPushDeduplicator: InventoryPushDeduplicator,
    @Named("inventoryUpdateBatchSize") private val inventoryUpdateBatchSize: Int,
    @Named("brandInventoryPusherPageSize") private val brandInventoryPusherPageSize: Int,
) {

    private fun shouldPushInventory(): Boolean {
        return transactor.callReplicaReadOnly { session ->
            val brandLinkToken = brandLinkScoping.brandLinkToken
            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, brandLinkToken)

            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)

            if (!dbBrandLink.inventory_sync_enabled) {
                logger.filteredInfo(brandLinkScoping.brandLinkToken) {
                    "Brand ${brandLinkScoping.brandLinkToken} $brandLinkToken has inventory sync disabled. Skipping..."
                }
            }

            dbBrandLink.inventory_sync_enabled
        }
    }

    /**
     * Finds all inventory updates that happened after [after] — tracked inventory counts, plus
     * untracked MIRROR_POS options when this brand mirrors them — and pushes them to Faire in pages.
     * Pushes everything, if [after] is null.
     *
     * Both sources are paged through a single unified, timestamp-ordered query (see
     * InventoryPusherPage.sq) so that one checkpoint can safely represent "everything from both
     * sources has been pushed up to this point".
     *
     * Calls [onPagePushed] after every page (e.g. for lock refresh).
     *
     * Calls [onTimestampDrained] once all pages sharing the same max `updatedAt` have been pushed,
     * making it safe to advance a persisted checkpoint to that timestamp. Advancing the checkpoint
     * on every page is unsafe: `TimestampIteratorManager.iterateForward` applies a +1 s MIN_STEP
     * when the lagged timestamp is at or before the stored cursor, so repeated calls with the same
     * `maxUpdatedAt` push the cursor past that timestamp. A subsequent job restart would then use a
     * strict `updatedAt >` predicate and permanently skip any remaining rows that share that timestamp.
     */
    fun updateAfterPaginated(
        after: Instant?,
        triggeredBy: InventoryPushType,
        onPagePushed: () -> Unit = {},
        onTimestampDrained: (maxUpdatedAt: DateTime) -> Unit = {},
    ) {
        if (!shouldPushInventory()) {
            return
        }

        val posLinkId = brandLinkScoping.posLinkId
        var cursor: PusherPaginationCursor = PusherPaginationCursor.Start
        var pageNumber = 0
        var lastPushedMaxUpdatedAt: DateTime? = null

        while (cursor !is PusherPaginationCursor.End) {
            val pageResult = transactor.callReplicaReadOnly { session ->
                InventoryCountQueries.getInventoryPusherPage(
                    queries = shopIntegrationDatabaseProvider.get().inventoryPusherPageQueries,
                    posLinkId = posLinkId,
                    cursor = cursor,
                    updatedAfter = after,
                    includeUntrackedMirrorPos = shouldMirrorUntrackedInventory(session),
                    batchSize = brandInventoryPusherPageSize,
                )
            }

            cursor = pageResult.cursor

            if (pageResult.records.isEmpty()) {
                break
            }

            val pageMinUpdatedAt = pageResult.records.first().updatedAt
            if (lastPushedMaxUpdatedAt != null && pageMinUpdatedAt > lastPushedMaxUpdatedAt) {
                onTimestampDrained(lastPushedMaxUpdatedAt)
            }

            pageNumber++
            pushPage(
                records = pageResult.records,
                triggeredBy = triggeredBy,
                skipAlreadyPushed = after != null,
            )

            lastPushedMaxUpdatedAt = pageResult.records.last().updatedAt
            logger.filteredInfo(
                token = brandLinkScoping.posLinkToken,
                metadata = mapOf(
                    "after" to (after?.toString() ?: "null"),
                    "triggeredBy" to triggeredBy.toString(),
                    "pageNumber" to pageNumber,
                    "recordsInPage" to pageResult.records.size,
                    "lastPushedMaxUpdatedAt" to lastPushedMaxUpdatedAt,
                    "posLinkId" to posLinkId,
                    "brandToken" to brandLinkScoping.faireBrandToken,
                ),
            ) { "Finished pushing inventory page" }

            onPagePushed()
        }

        if (lastPushedMaxUpdatedAt != null) {
            onTimestampDrained(lastPushedMaxUpdatedAt)
        }
    }

    /**
     * Finds all inventory counts corresponding to POS product options in [posProductOptionIds] and pushes them to Faire.
     */
    fun updatePosProductOptionIds(posProductOptionIds: List<Id<DbPosProductOption>>, triggeredBy: InventoryPushType) {
        if (!shouldPushInventory()) {
            return
        }

        val selectedLocationExternalIds = getSelectedLocationExternalIds()
        val inventoryUpdates = getInventoriesAndMaxUpdatedAtByPosProductOptionIds(
            posProductOptionIds = posProductOptionIds,
            selectedLocationExternalIds = selectedLocationExternalIds,
        ) ?: return

        // Perform inventory updates, batched by product id
        inventoryUpdates.inventoryUpdates.groupBy { it.productToken }.forEach { (_, inventoryUpdatesForProduct) ->
            pushIfInventoryUpdated(
                inventories = inventoryUpdatesForProduct,
                skipAlreadyPushed = triggeredBy == INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION,
            )
        }

        if (inventoryUpdates.avgUpdatedAt != null) {
            // The time since the inventory update which triggered this push
            val millisSinceUpdate =
                (clock.currentInstant().toEpochMilli() - inventoryUpdates.avgUpdatedAt.toEpochMilli()).toDouble()

            metricsClient.addDistributionMeasureV2(
                METRIC_PROPAGATION_TIME,
                millisSinceUpdate,
                listOf(SafeMetricLabel(LABEL_INVENTORY_PUSH_TYPE, triggeredBy)),
            )
        }
    }

    fun groupPosOptionIdsByProduct(
        posProductOptionIds: List<Id<DbPosProductOption>>,
    ): Map<Token<PRODUCT>, List<Id<DbPosProductOption>>> {
        if (posProductOptionIds.isEmpty()) {
            return mapOf()
        }

        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.getMatchedPosOptionIdsByProductTokens(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                posOptionIds = posProductOptionIds,
            )
        }
    }

    fun shouldPushInventoryForBrandLink(): Boolean {
        return shouldPushInventory()
    }

    /**
     * Pushes a pre-fetched page of inventory count records to Faire.
     * The caller is responsible for fetching the page (e.g. via InventoryCountQueries.getInventoryPusherPage)
     * and driving the pagination loop. This method performs no inventory count database queries.
     */
    private fun pushPage(
        records: List<ProductOptionExternalIdAndUpdatedAt>,
        triggeredBy: InventoryPushType,
        skipAlreadyPushed: Boolean,
    ) {
        if (records.isEmpty() || !shouldPushInventory()) {
            return
        }

        val selectedLocationExternalIds = getSelectedLocationExternalIds()
        val externalIds = records.mapToSet { it.productOptionExternalId }

        val inventoriesAndMaxUpdatedAt = getInventoriesAndMaxUpdatedAt { session ->
            val inventoryUpdates = getInternalProductOptionInventory(
                session = session,
                externalIds = externalIds,
                selectedLocationExternalIds = selectedLocationExternalIds,
            )
            if (inventoryUpdates.isEmpty()) {
                return@getInventoriesAndMaxUpdatedAt null
            }
            val avgUpdatedAt = Instant.ofEpochMilli(
                records.map { it.updatedAt.millis }.average().toLong(),
            )
            InventoriesAndMaxUpdatedAt(
                inventoryUpdates = inventoryUpdates,
                avgUpdatedAt = avgUpdatedAt,
            )
        } ?: return

        inventoriesAndMaxUpdatedAt.inventoryUpdates.groupBy { it.productToken }
            .forEach { (_, inventoryUpdatesForProduct) ->
                pushIfInventoryUpdated(
                    inventories = inventoryUpdatesForProduct,
                    skipAlreadyPushed = skipAlreadyPushed,
                )
            }

        if (inventoriesAndMaxUpdatedAt.avgUpdatedAt != null) {
            val avgMillisSinceUpdate =
                (clock.currentInstant().toEpochMilli() - inventoriesAndMaxUpdatedAt.avgUpdatedAt.toEpochMilli()).toDouble()

            metricsClient.addDistributionMeasureV2(
                METRIC_PROPAGATION_TIME,
                avgMillisSinceUpdate,
                listOf(SafeMetricLabel(LABEL_INVENTORY_PUSH_TYPE, triggeredBy)),
            )
        }
    }

    private fun getSelectedLocationExternalIds(): Collection<String> {
        val posLinkId = brandLinkScoping.posLinkId

        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            if (isStartingInventoryEnabled()) {
                return@callReplicaReadOnly shopifyInventoryUnitsResolver.resolveSelectedLocationExternalIds(
                    session = session,
                    dbBrandLink = dbBrandLink,
                )
            }
            SyncedPosLocationResolver.resolve(
                inventorySyncMode = dbBrandLink.inventorySyncMode,
                brandLinkToken = dbBrandLink.token,
                selectedLocations = {
                    dbBrandLink.inventorySyncPosLocations.map {
                        SelectedLocation(externalId = it.external_id, isActive = it.status == DbPosLocation.Status.ACTIVE)
                    }
                },
                activeLocationExternalIds = { PosLocationQueries.findActiveExternalIds(session, posLinkId).toSet() },
            )
        }
    }

    private fun pushIfInventoryUpdated(
        inventories: List<InternalProductOptionInventoryByProduct>,
        skipAlreadyPushed: Boolean,
    ) {
        inventoryPushDeduplicator.pushIfInventoryUpdated(
            brandToken = brandLinkScoping.faireBrandToken,
            posLinkId = brandLinkScoping.posLinkId,
            potentialPushes = inventories.map { inventory ->
                PotentialInventoryPush(
                    inventoryUpdate = inventory.inventoryUpdate,
                    posProductOptionExternalId = inventory.posProductOptionExternalId,
                )
            },
            skipAlreadyPushed = skipAlreadyPushed,
            push = ::pushInventoryCountsToFaire,
        )
    }

    private fun pushInventoryCountsToFaire(
        inventoryUpdates: List<InternalProductOptionInventory>,
    ) {
        if (inventoryUpdates.isEmpty()) return

        for (inventoryUpdateBatch in inventoryUpdates.chunked(inventoryUpdateBatchSize)) {
            val optionInventories = inventoryUpdateBatch.mapNotNull { inventory ->
                inventory.productOptionToken?.let { tokenString ->
                    InternalResetAvailableInventoryLevelsRequest.OptionInventory(
                        productOptionToken = tokenString,
                        availableQuantity = InventoryQuantity.fromNullableLong(inventory.quantity).toProto(),
                    )
                }
            }

            logger.filteredInfo(brandLinkScoping.brandLinkToken) {
                val debugJson = gson.toJson(optionInventories)
                "Pushing available inventory levels: quantities = $debugJson"
            }

            SynchronizationMetric.record(
                value = inventoryUpdates.size,
                labels = SynchronizationMetric.getSyncLabelsForFaire(
                    dataStream = INVENTORY_LEVEL,
                    direction = PUSH,
                    action = CREATE_OR_UPDATE,
                    posIntegrationSource = brandLinkScoping.posSource,
                ),
            )

            @Suppress("DoNotCallGrpcCallExecuteBlockingDirectly")
            catalogsInventoryClient.InternalResetAvailableInventoryLevels().executeBlocking(
                InternalResetAvailableInventoryLevelsRequest(
                    brandToken = brandLinkScoping.faireBrandToken.id,
                    inventoryUpdates = optionInventories,
                    changeSource = SHOP_INTEGRATION_SOURCE.toProto(),
                ),
            )
        }
    }

    private fun getInventoriesAndMaxUpdatedAtByPosProductOptionIds(
        posProductOptionIds: List<Id<DbPosProductOption>>,
        selectedLocationExternalIds: Collection<String>,
    ): InventoriesAndMaxUpdatedAt? {
        return getInventoriesAndMaxUpdatedAt { session ->
            val dbPosProductOptions = posProductOptionIds.map { session.load(it) }
            val externalIds = dbPosProductOptions.mapToSet { it.external_id }
            val inventoryCounts = findExternalIdsWithInventoryCounts(session, externalIds)

            val externalIdsToPush = inventoryCounts.externalIds +
                untrackedMirrorPosExternalIds(session, dbPosProductOptions)

            if (externalIdsToPush.isEmpty()) {
                return@getInventoriesAndMaxUpdatedAt null
            }

            InventoriesAndMaxUpdatedAt(
                inventoryUpdates = getInternalProductOptionInventory(
                    session = session,
                    externalIds = externalIdsToPush,
                    selectedLocationExternalIds = selectedLocationExternalIds,
                ),
                avgUpdatedAt = inventoryCounts.maxUpdatedAt?.toJavaInstant(),
            )
        }
    }

    private fun getInventoriesAndMaxUpdatedAt(
        computeInventoriesAndMaxUpdatedAt: (session: ReadSession) -> InventoriesAndMaxUpdatedAt?,
    ): InventoriesAndMaxUpdatedAt? {
        return transactor.callReplicaReadOnly { session ->
            computeInventoriesAndMaxUpdatedAt(session)
        }
    }

    private fun untrackedMirrorPosExternalIds(
        session: ReadSession,
        dbPosProductOptions: List<DbPosProductOption>,
    ): Set<String> {
        if (!shouldMirrorUntrackedInventory(session)) {
            return setOf()
        }
        return dbPosProductOptions
            .filter { it.track_inventory == false }
            .mapToSet { it.external_id }
    }

    private fun getInternalProductOptionInventory(
        session: ReadSession,
        externalIds: Set<String>,
        selectedLocationExternalIds: Collection<String>,
    ): List<InternalProductOptionInventoryByProduct> {
        val dbBrandProductOptionMatchesByExternalId = mutableMapOf<String, List<DbBrandProductOptionMatch>>()
        val totalQuantitiesByExternalId = mutableMapOf<String, Long>()

        for (externalIdChunk in externalIds.chunked(EXTERNAL_OPTION_ID_CHUNK_SIZE)) {
            dbBrandProductOptionMatchesByExternalId.putAll(
                BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                    session = session,
                    brandLinkId = brandLinkScoping.brandLinkId,
                    posOptionExternalIds = externalIdChunk,
                ).groupBy { it.pos_product_option!!.external_id },
            )

            totalQuantitiesByExternalId.putAll(
                InventoryCountQueries.getTotalQuantitiesByPosProductOptionExternalIds(
                    session = session,
                    posLinkId = brandLinkScoping.posLinkId,
                    selectedLocationExternalIds = selectedLocationExternalIds,
                    posProductOptionExternalIds = externalIdChunk,
                ),
            )
        }

        val brandToken = brandLinkScoping.faireBrandToken
        val dbBrandLink = session.load<DbBrandLink>(brandLinkScoping.brandLinkId)

        val shouldUseLegacyCasePackLogic = dbBrandLink.shopifySellingMethodUpdatedAt == null &&
            settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617)
        val isStartingInventoryEnabled = isStartingInventoryEnabled()

        return externalIds.mapNotNull { externalId ->
            val dbBrandProductOptionMatches = dbBrandProductOptionMatchesByExternalId[externalId]
                ?: return@mapNotNull null

            val isUntracked = dbBrandProductOptionMatches.first().pos_product_option?.track_inventory == false
            if (isUntracked) {
                return@mapNotNull buildUntrackedInventoryUpdates(session, dbBrandLink, externalId, dbBrandProductOptionMatches)
            }

            val totalQuantity = totalQuantitiesByExternalId[externalId] ?: 0L

            dbBrandProductOptionMatches.map { dbBrandProductOptionMatch ->
                val dbProductOption = dbBrandProductOptionMatch.faire_product_option
                logger.filteredInfo(brandLinkScoping.brandLinkToken) {
                    "New inventory level for ${dbProductOption.token} = $totalQuantity"
                }

                val finalQuantity = if (isStartingInventoryEnabled) {
                    shopifyInventoryUnitsResolver.toFaireUnits(
                        session = session,
                        dbBrandLink = dbBrandLink,
                        posUnits = totalQuantity,
                        faireProductUnitMultiplier = dbProductOption.product.unitMultiplier,
                        shouldUseLegacyCasePackLogic = shouldUseLegacyCasePackLogic,
                    )
                } else if (shouldUseLegacyCasePackLogic) {
                    val unitMultiplier = dbProductOption.product.unitMultiplier
                    if (unitMultiplier == null) {
                        logger.warn("Should multiply by case size but missing unit multiplier for ${dbProductOption.token}]")
                    }
                    totalQuantity * (unitMultiplier ?: 1)
                } else {
                    val effectiveCaseSize = shopifyCaseSizeResolver.resolve(
                        shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                        faireProductUnitMultiplier = dbProductOption.product.unitMultiplier,
                        defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
                    )
                    totalQuantity * effectiveCaseSize
                }

                InternalProductOptionInventoryByProduct(
                    inventoryUpdate = InternalProductOptionInventory(
                        productOptionToken = dbProductOption.token.id,
                        quantity = finalQuantity,
                    ),
                    productToken = dbBrandProductOptionMatch.faire_product_option.productToken,
                    posProductOptionExternalId = externalId,
                )
            }
        }.flatten()
    }

    private fun isStartingInventoryEnabled(): Boolean {
        return settings.get(brandLinkScoping.faireBrandToken, ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020)
    }

    private fun shouldMirrorUntrackedInventory(session: ReadSession): Boolean {
        val dbBrandLink = session.load<DbBrandLink>(brandLinkScoping.brandLinkId)
        return shouldMirrorUntrackedInventory(dbBrandLink.untrackedInventoryHandling)
    }

    private fun shouldMirrorUntrackedInventory(untrackedInventoryHandling: UntrackedInventoryHandling?): Boolean {
        return settings.get(brandLinkScoping.faireBrandToken, ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619) &&
            untrackedInventoryHandling == UntrackedInventoryHandling.MIRROR_POS
    }

    private fun findExternalIdsWithInventoryCounts(
        session: ReadSession,
        externalIds: Set<String>,
    ): ExternalIdsWithInventoryCounts {
        val externalIdsWithInventoryCount = mutableSetOf<String>()
        var maxUpdatedAt: DateTime? = null

        for (externalIdChunk in externalIds.chunked(EXTERNAL_OPTION_ID_CHUNK_SIZE)) {
            val idsAndUpdatedAt = InventoryCountQueries.getPosProductOptionExternalIdsIfInventoryCountExists(
                session = session,
                posLinkId = brandLinkScoping.posLinkId,
                posProductOptionExternalIds = externalIdChunk,
            )
            externalIdsWithInventoryCount.addAll(idsAndUpdatedAt.mapToSet { it.productOptionExternalId })

            if (idsAndUpdatedAt.isNotEmpty()) {
                val maxUpdatedAtForChunk = idsAndUpdatedAt.maxOf { it.updatedAt }
                if (maxUpdatedAt == null || maxUpdatedAtForChunk > maxUpdatedAt) {
                    maxUpdatedAt = maxUpdatedAtForChunk
                }
            }
        }

        return ExternalIdsWithInventoryCounts(
            externalIds = externalIdsWithInventoryCount,
            maxUpdatedAt = maxUpdatedAt,
        )
    }

    private fun buildUntrackedInventoryUpdates(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        externalId: String,
        dbBrandProductOptionMatches: List<DbBrandProductOptionMatch>,
    ): List<InternalProductOptionInventoryByProduct>? {
        if (!shouldMirrorUntrackedInventory(dbBrandLink.untrackedInventoryHandling)) {
            return null
        }

        // When track_inventory == false, the variant is untracked and inventory counts are
        // irrelevant. Any remaining DbInventoryCount rows are eventual-consistency artifacts
        // from asynchronous cleanup. Under MIRROR_POS, always mirror as Untracked.
        return dbBrandProductOptionMatches.map { dbBrandProductOptionMatch ->
            InternalProductOptionInventoryByProduct(
                inventoryUpdate = InternalProductOptionInventory(
                    productOptionToken = dbBrandProductOptionMatch.faire_product_option.token.id,
                    quantity = null,
                ),
                productToken = dbBrandProductOptionMatch.faire_product_option.productToken,
                posProductOptionExternalId = externalId,
            )
        }
    }

    private data class InventoriesAndMaxUpdatedAt(
        val inventoryUpdates: List<InternalProductOptionInventoryByProduct>,
        val avgUpdatedAt: Instant?,
    )

    private data class ExternalIdsWithInventoryCounts(
        val externalIds: Set<String>,
        val maxUpdatedAt: DateTime?,
    )

    private data class InternalProductOptionInventoryByProduct(
        val inventoryUpdate: InternalProductOptionInventory,
        val productToken: Token<PRODUCT>,
        val posProductOptionExternalId: String,
    )

    enum class InventoryPushType {
        // PosSyncEvent for specific product options
        INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION,

        // PosSyncEvent with no product options specified
        INVENTORY_BULK_UPDATE_EVENT,
        INVENTORY_PUSHER_TASK,
        PRODUCT_MATCH,
        ORDER_CANCELLED,
        UNIT_MULTIPLIER_CHANGE,
    }

    companion object {
        const val METRIC_PROPAGATION_TIME = "fairesync.inventory.update_propagation_time_ms"
        const val LABEL_INVENTORY_PUSH_TYPE = "inventory_push_type"
    }
}
