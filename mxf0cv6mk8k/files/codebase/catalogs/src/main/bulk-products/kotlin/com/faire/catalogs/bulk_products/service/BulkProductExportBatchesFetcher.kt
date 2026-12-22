@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagQueries
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val EXPORT_BATCH_DISPLAY_DURATION_IN_DAYS = 30

internal data class BulkProductExportBatchSummary(
    val batchOperationToken: Token<BATCH_OPERATION>,
    val kind: BulkProductExportChunkKind,
    val bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>?,
    val status: BulkProductExportBatchStatus,
    val createdAt: DateTime,
    val completedAt: DateTime?,
    val expiresAt: DateTime?,
    val requestedByUserToken: Token<USER>,
    val chunks: List<BulkProductExportChunkSummary>,
    val context: BulkProductExportContext?,
)

internal data class BulkProductExportChunkSummary(
    val chunkNumber: Int,
    val status: BulkProductExportChunkStatus,
    val fileName: String,
    val startingKey: String?,
    val endingKey: String?,
)

internal data class BulkProductExportContext(
    val includeUnpublished: Boolean,
    val selectedProductCount: Int?,
    val productFilters: BrandProductsFilterRequest?,
    val filterTokenLabels: Map<String, String>,
)

@Singleton
internal class BulkProductExportBatchesFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val taxonomyLoader: BaseTaxonomyLoader,
) {
    fun fetch(brandToken: Token<BRAND>): List<BulkProductExportBatchSummary> {
        val now = clock.currentDateTime()
        val includeContext = settings.get(brandToken, ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204)
        return transactor.callReplicaReadOnly { session ->
            val chunksByBatchOperationToken = CatalogsBulkProductExportChunkQueries.findByBrandTokenCreatedAfter(
                session = session,
                brandToken = brandToken,
                createdAfter = now.minusDays(EXPORT_BATCH_DISPLAY_DURATION_IN_DAYS),
            ).groupBy { it.batchOperationToken }
            if (chunksByBatchOperationToken.isEmpty()) return@callReplicaReadOnly listOf()

            val batchOperationsByToken = BatchOperationQueries
                .findByTokensWithEagerLoadedItems(session, chunksByBatchOperationToken.keys)
                .associateBy { it.token }
            val contextsByBatchOperationToken = if (includeContext) {
                findContexts(session, brandToken, batchOperationsByToken.keys)
            } else {
                mapOf()
            }

            chunksByBatchOperationToken.mapNotNull { (batchOperationToken, chunks) ->
                batchOperationsByToken[batchOperationToken]?.let {
                    toSummary(session, it, chunks, contextsByBatchOperationToken[batchOperationToken], now)
                }
            }
        }.sortedByDescending { it.createdAt }
    }

    private fun findContexts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        batchOperationTokens: Collection<Token<BATCH_OPERATION>>,
    ): Map<Token<BATCH_OPERATION>, BulkProductExportContext> {
        val dbRuns = CatalogsBulkProductExportRunQueries.findByBatchOperationTokens(session, batchOperationTokens)
        val productFiltersByBatchOperationToken = dbRuns.associate { it.batchOperationToken to it.productFilters() }
        val labelsByToken = findFilterTokenLabels(
            session = session,
            brandToken = brandToken,
            productFilters = productFiltersByBatchOperationToken.values.filterNotNull(),
        )
        return dbRuns.associate { dbRun ->
            val productFilters = productFiltersByBatchOperationToken[dbRun.batchOperationToken]
            val labelledTokens = productFilters?.labelledTokenValues().orEmpty()
            dbRun.batchOperationToken to BulkProductExportContext(
                includeUnpublished = dbRun.includeUnpublished,
                selectedProductCount = dbRun.selectedProductCount,
                productFilters = productFilters,
                filterTokenLabels = labelsByToken.filterKeys { it in labelledTokens },
            )
        }
    }

    private fun findFilterTokenLabels(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productFilters: List<BrandProductsFilterRequest>,
    ): Map<String, String> {
        val productTypeLabels = productFilters
            .flatMap { it.valuesFor(ProductViewColumn.PRODUCT_TYPE) }
            .mapNotNull { token ->
                token.toTokenOrNull<TAXONOMY_TYPE>()
                    ?.let { taxonomyLoader.getTaxonomyTypeByTokenOrNull(it)?.name }
                    ?.let { token to it }
            }
        val brandProductTagTokens = productFilters
            .flatMap { it.valuesFor(ProductViewColumn.BRAND_PRODUCT_TAG) }
            .mapNotNullToSet { it.toTokenOrNull<BRAND_PRODUCT_TAG>() }
        val brandProductTagLabels = CatalogsBrandProductTagQueries.findByTokens(session, brandProductTagTokens)
            .filter { it.brandToken == brandToken }
            .map { it.token.id to it.name }
        return (productTypeLabels + brandProductTagLabels).toMap()
    }

    private fun toSummary(
        session: ReadSession,
        dbBatchOperation: DbBatchOperation,
        chunks: List<DbCatalogsBulkProductExportChunk>,
        context: BulkProductExportContext?,
        now: DateTime,
    ): BulkProductExportBatchSummary {
        val itemStatesByItemToken = dbBatchOperation.items.associate { it.itemToken to BulkProductExportItemState(it) }
        val itemStates = itemStatesByItemToken.values
        val firstItemToken = chunks.first().batchOperationItemToken
        val kind = BulkProductExportChunkKindResolver.resolveKind(firstItemToken)
        return BulkProductExportBatchSummary(
            batchOperationToken = dbBatchOperation.token,
            kind = kind,
            bulkProductImportRunToken = BulkProductExportChunkKindResolver.annotatedFileRunToken(firstItemToken),
            status = BulkProductExportBatchStatusResolver.resolveBatchStatus(itemStates, now),
            createdAt = dbBatchOperation.createdAt,
            completedAt = BulkProductExportBatchStatusResolver.resolveCompletedAt(itemStates),
            expiresAt = BulkProductExportBatchStatusResolver.resolveExpiresAt(itemStates),
            requestedByUserToken = dbBatchOperation.userToken,
            chunks = chunks.sortedBy { it.chunkNumber }.map { chunk ->
                BulkProductExportChunkSummary(
                    chunkNumber = chunk.chunkNumber,
                    status = BulkProductExportBatchStatusResolver.resolveChunkStatus(itemStatesByItemToken[chunk.batchOperationItemToken]),
                    fileName = BulkProductExportChunkKindResolver.resolveFileName(chunk.batchOperationItemToken, chunk.chunkNumber),
                    startingKey = chunk.startingKey.takeIf { kind == BulkProductExportChunkKind.CATALOG },
                    endingKey = chunk.endingKey.takeIf { kind == BulkProductExportChunkKind.CATALOG },
                )
            },
            context = context,
        )
    }
}

private fun BrandProductsFilterRequest.labelledTokenValues(): List<String> {
    return valuesFor(ProductViewColumn.PRODUCT_TYPE) + valuesFor(ProductViewColumn.BRAND_PRODUCT_TAG)
}

private fun BrandProductsFilterRequest.valuesFor(column: ProductViewColumn): List<String> {
    return brandProductFilters.filter { it.productViewColumn == column }.mapNotNull { it.stringValue }
}
