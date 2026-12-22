package com.faire.catalogs.bulk_products.service

import com.faire.api.common.isTokenOf
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.persistence.queries.BulkImportProductCatalogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_DELETED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.Settings
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/** Keeps the upload report readable while product replication catches up or the primary read fails. */
internal class EntityLevelBulkProductImportRunLogIterator @AssistedInject internal constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val settings: Settings,
    @Assisted private val brandToken: Token<BRAND>,
    @Assisted private val bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    @Assisted private val pageSize: Int,
) : Iterator<List<EntityLevelBulkProductImportRunLog>> {

    private var nextPage: List<EntityLevelBulkProductImportRunLog> = listOf()
    private var lastRowNum: Int? = null
    private var lastId: Id<DbCatalogsBulkProductImportRunLog>? = null

    init {
        require(pageSize > 0) { "Page size must be greater than 0" }
        nextPage = loadNextPage()
    }

    override fun hasNext(): Boolean = nextPage.isNotEmpty()

    override fun next(): List<EntityLevelBulkProductImportRunLog> {
        if (!hasNext()) {
            return listOf()
        }

        val page = nextPage
        nextPage = loadNextPage()
        return page
    }

    private fun loadNextPage(): List<EntityLevelBulkProductImportRunLog> {
        val overlayLiveLifecycle = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        val page = loadReplicaPage(overlayLiveLifecycle)
        val pageLastId = page.lastId ?: return listOf()

        val logs = if (page.missingProductTokensByIndex.isEmpty()) {
            page.logs
        } else {
            // A primary read must run outside the replica transaction to see newer writes.
            val products = loadProductsFromPrimary(page.missingProductTokensByIndex.values.toSet())
            page.logs.mapIndexed { index, log ->
                val token = page.missingProductTokensByIndex[index] ?: return@mapIndexed log
                val product = products[token.id] ?: return@mapIndexed log
                log.copy(
                    productName = product.name,
                    productLifecycleState = product.lifecycleState.takeIf { overlayLiveLifecycle },
                )
            }
        }

        lastId = pageLastId
        lastRowNum = logs.last().rowNumber
        return logs
    }

    private fun loadProductsFromPrimary(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<String, BulkImportProductCatalogQueries.ProductTokenNameAndLifecycle> {
        return runCatching {
            transactor.callPrimaryReadOnly { session ->
                BulkImportProductCatalogQueries.findNamesAndLifecycleStates(session, brandToken, productTokens)
            }
        }.getOrElse { failure ->
            logger.warn(
                failure,
                "Bulk upload report could not read missing products from the primary; retaining replica results",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "runToken" to bulkProductImportRunToken.id,
                    "productTokenCount" to productTokens.size,
                ),
            )
            mapOf()
        }
    }

    private fun loadReplicaPage(overlayLiveLifecycle: Boolean): ReplicaPage {
        return transactor.callReplicaReadOnly { session ->
            val dbBulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
                session,
                bulkProductImportRunToken,
                brandToken,
            )

            val dbBulkProductImportRunLogs = CatalogsBulkProductImportRunLogQueries.findEntityLevelLogsByBulkProductImportRun(
                session = session,
                importRunId = dbBulkProductImportRun.id,
                limit = pageSize,
                lastRowNum = lastRowNum,
                lastId = lastId,
                fileLevelNotesAtRunLevel = overlayLiveLifecycle,
            )

            if (dbBulkProductImportRunLogs.isEmpty()) {
                return@callReplicaReadOnly ReplicaPage(listOf(), null)
            }

            val productTokensToGetNamesFor = dbBulkProductImportRunLogs.mapNotNullToSet { runLog ->
                val productToken = runLog.rootEntityToken?.takeIf { it.isTokenOf(PRODUCT) }
                    ?: runLog.rowKey?.takeIf { it.isTokenOf(PRODUCT) }
                productToken?.toToken<PRODUCT>()
            }

            val namesFromDb = settings.get(brandToken, BULK_LOG_ITERATOR_GET_PRODUCT_NAMES_FROM_DB)
            val useLiveCatalogNames = overlayLiveLifecycle || namesFromDb
            val liveCatalogByTokenId = if (useLiveCatalogNames) {
                BulkImportProductCatalogQueries.findNamesAndLifecycleStates(
                    session = session,
                    brandToken = brandToken,
                    productTokens = productTokensToGetNamesFor,
                )
            } else {
                mapOf()
            }
            val productNamesByTokens = if (useLiveCatalogNames) {
                liveCatalogByTokenId.mapValues { (_, product) -> product.name }
            } else {
                wireCache.getProductsByTokens(productTokensToGetNamesFor)
                    .map { (token, product) -> token.id to product.name }
                    .toMap()
            }

            val missingProductTokensByIndex = mutableMapOf<Int, Token<PRODUCT>>()
            val logs = dbBulkProductImportRunLogs.mapIndexed { index, runLog ->
                val rootEntityToken = runLog.rootEntityToken
                val rowKey = runLog.rowKey
                val catalogProductToken = rootEntityToken?.takeIf { it.isTokenOf(PRODUCT) }
                    ?: rowKey.takeIf { it.isTokenOf(PRODUCT) }
                if (useLiveCatalogNames && catalogProductToken != null && catalogProductToken !in liveCatalogByTokenId) {
                    missingProductTokensByIndex[index] = catalogProductToken.toToken()
                }
                val productName = rootEntityToken?.let { productNamesByTokens[it] }
                    ?: rowKey?.let { productNamesByTokens[it] }
                    ?: rowKey
                EntityLevelBulkProductImportRunLog(
                    runToken = runLog.bulkProductImportRun.token.id,
                    rowNumber = runLog.rowNumber,
                    productName = productName,
                    productToken = runLog.rootEntityToken ?: rowKey.takeIf { it.isTokenOf(PRODUCT) },
                    status = runLog.status,
                    action = runLog.rootEntityAction,
                    statusMessage = runLog.statusMessage,
                    englishStatusMessage = runLog.englishStatusMessage,
                    issues = runLog.toIssues(),
                    productLifecycleState = if (overlayLiveLifecycle) {
                        catalogProductToken?.let { token ->
                            liveCatalogByTokenId[token]?.lifecycleState
                                ?: lifecycleStateFromCreateAction(runLog.rootEntityAction)
                        }
                    } else {
                        null
                    },
                    draftOrigin = runLog.draftOrigin,
                )
            }

            ReplicaPage(logs, dbBulkProductImportRunLogs.last().id, missingProductTokensByIndex)
        }
    }

    private fun lifecycleStateFromCreateAction(action: EntityAction?): LifecycleState? = when (action) {
        ENTITY_CREATED_DRAFT -> LifecycleState.DRAFT
        ENTITY_CREATED -> LifecycleState.PUBLISHED
        ENTITY_UPDATED, ENTITY_UNCHANGED, ENTITY_DELETED, null -> null
    }

    interface Factory {
        fun create(
            brandToken: Token<BRAND>,
            bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
            pageSize: Int,
        ): EntityLevelBulkProductImportRunLogIterator
    }
}

private class ReplicaPage(
    val logs: List<EntityLevelBulkProductImportRunLog>,
    val lastId: Id<DbCatalogsBulkProductImportRunLog>?,
    val missingProductTokensByIndex: Map<Int, Token<PRODUCT>> = mapOf(),
)
