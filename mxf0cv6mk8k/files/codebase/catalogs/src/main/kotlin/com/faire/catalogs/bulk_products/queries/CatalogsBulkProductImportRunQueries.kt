package com.faire.catalogs.bulk_products.queries

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLogTable
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverviewTable
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunTable
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunLogQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.persistence.EntityWithTokenIdQueriesImpl
import com.faire.persistence.Id
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_DELETED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_LISTING_QUALITY_WARNING
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

object CatalogsBulkProductImportRunQueries :
    EntityWithTokenIdQueriesImpl<DbCatalogsBulkProductImportRun, BULK_PRODUCT_IMPORT_RUN>(
        DbCatalogsBulkProductImportRun::class.java,
    ) {

    fun findById(
        session: ReadSession,
        id: Id<DbCatalogsBulkProductImportRun>,
    ): DbCatalogsBulkProductImportRun {
        return findByIdOrNull(session, id)
            ?: throw notFound(message = "No DbCatalogsBulkProductImportRun found with id $id")
    }

    fun findByIdOrNull(
        session: ReadSession,
        id: Id<DbCatalogsBulkProductImportRun>,
    ): DbCatalogsBulkProductImportRun? {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunTable) { runs ->
            addEq(runs.id, id)
        }.uniqueResult()
    }

    fun findBulkProductImportRunByTokenFor(
        session: ReadSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
    ): DbCatalogsBulkProductImportRun {
        val dbBulkProductImportRun = findByToken(session, bulkProductImportRunToken)
        requireRunOfBrand(bulkProductImportRunToken, dbBulkProductImportRun.brandToken, brandToken)
        return dbBulkProductImportRun
    }

    /**
     * Loads the brand's run with its row locked until commit, for callers that change it. Concurrent writers that
     * also lock wait for each other instead of failing the run's version check, and every change still goes through
     * the versioned entity save that the entity change log and the run's replication event listen to. Throws not
     * found, like [findBulkProductImportRunByTokenFor], when the run does not exist or belongs to another brand.
     */
    fun findBulkProductImportRunByTokenForUpdate(
        session: WriteSession,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
    ): DbCatalogsBulkProductImportRun {
        val dbBulkProductImportRun = findByTokenForUpdate(session, bulkProductImportRunToken)
        requireRunOfBrand(bulkProductImportRunToken, dbBulkProductImportRun.brandToken, brandToken)
        return dbBulkProductImportRun
    }

    private fun requireRunOfBrand(
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        runBrandToken: Token<BRAND>,
        brandToken: Token<BRAND>,
    ) {
        if (runBrandToken != brandToken) {
            throw notFound(
                entityToken = bulkProductImportRunToken,
                message = "Could not find bulk product import run with token ${bulkProductImportRunToken.id}",
            )
        }
    }

    fun existsByBrandTokenAndLinesheetType(
        session: ReadSession,
        brandToken: Token<BRAND>,
        linesheetType: LinesheetConfigType,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunTable) { runs ->
            addEq(runs.brandToken, brandToken)
            addEq(runs.linesheetType, linesheetType)
        }.exists()
    }

    fun findByBrandTokenAndImportTypesSince(
        session: ReadSession,
        brandToken: Token<BRAND>,
        importTypes: List<BulkProductImportRun.ImportType>,
        importStatuses: List<BulkProductImportRun.ImportStatus>,
        since: DateTime,
        pageNumber: Int? = null,
        pageSize: Int? = null,
        userToken: Token<USER>? = null,
    ): QueryResultWithTotalCount<DbCatalogsBulkProductImportRun> {
        val query = session.createYawnCriteria(DbCatalogsBulkProductImportRunTable) { importRuns ->
            addEq(importRuns.brandToken, brandToken)
            addIn(importRuns.type, importTypes)
            if (importStatuses.isNotEmpty()) {
                addIn(importRuns.status, importStatuses)
            }
            addGe(importRuns.createdAt, since)
            if (userToken != null) {
                addEq(importRuns.userToken, userToken)
            }
        }

        return if (pageNumber != null && pageSize != null) {
            val paginatedResults = query.listPaginatedWithTotalResults(
                page = PageNumber.oneIndexed(pageNumber) / pageSize,
                orders = listOf { YawnQueryOrder.desc(createdAt) },
                uniqueColumn = { id },
            )
            QueryResultWithTotalCount(results = paginatedResults.results, totalCount = paginatedResults.totalResults)
        } else {
            val results = query.list()
            QueryResultWithTotalCount(results = results, totalCount = results.size.toLong())
        }
    }

    fun singleByBatchOperationTokenOrNull(
        session: ReadSession,
        batchToken: Token<BATCH_OPERATION>,
    ): DbCatalogsBulkProductImportRun? {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunTable) { importRuns ->
            addEq(importRuns.batchOperationToken, batchToken)
        }.uniqueResult()
    }

    fun findStaleRunCandidatePage(
        session: ReadSession,
        updatedAfter: DateTime,
        updatedBefore: DateTime,
        limit: Int,
        after: StaleRunCandidate?,
    ): List<StaleRunCandidate> {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunTable) { runs ->
            addIn(runs.status, listOf(SUBMITTED, IN_PROGRESS))
            addIsNotNull(runs.batchOperationToken)
            addGe(runs.updatedAt, updatedAfter)
            addLt(runs.updatedAt, updatedBefore)
            if (after != null) {
                addOr(
                    YawnRestrictions.gt(runs.updatedAt, after.updatedAt),
                    YawnRestrictions.and(
                        YawnRestrictions.eq(runs.updatedAt, after.updatedAt),
                        YawnRestrictions.gt(runs.id, after.id),
                    ),
                )
            }
            orderAsc(runs.updatedAt)
            orderAsc(runs.id)
            project(
                CatalogsBulkProductImportRunQueries_StaleRunCandidateProjection.create(
                    id = runs.id,
                    token = runs.token,
                    updatedAt = runs.updatedAt,
                ),
            )
        }.maxResults(limit).list()
    }

    @YawnProjection
    data class StaleRunCandidate(
        val id: Id<DbCatalogsBulkProductImportRun>,
        val token: Token<BULK_PRODUCT_IMPORT_RUN>,
        val updatedAt: DateTime,
    )

    fun tokenByBatchOperationTokenOrNull(
        session: ReadSession,
        batchToken: Token<BATCH_OPERATION>,
    ): Token<BULK_PRODUCT_IMPORT_RUN>? {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunTable) { importRuns ->
            addEq(importRuns.batchOperationToken, batchToken)
            project(importRuns.token)
        }.distinct().uniqueResult()
    }

    fun findBulkOverviewCountsForImportRuns(
        session: ReadSession,
        dbRuns: List<DbCatalogsBulkProductImportRun>,
    ): List<DbCatalogsBulkProductImportRunOverview> {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunOverviewTable) { overviews ->
            addEq(overviews.deleted, false)
            val importRuns = join(overviews.bulkProductImportRun)
            addIn(importRuns.id, dbRuns.map { it.id })
        }.list()
    }

    fun computeImportRunOverviewCounts(
        session: ReadSession,
        importRun: DbCatalogsBulkProductImportRun,
        fileLevelNotesAtRunLevel: Boolean,
    ): BulkProductImportRunOverview {
        val logStatusCounts = session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            addEq(logs.bulkProductImportRun.foreignKey, importRun.token)
            if (fileLevelNotesAtRunLevel) {
                add(CatalogsBulkProductImportRunLogQueries.isNotFileLevelNote(logs))
            }
            project(
                CatalogsBulkProductImportRunQueries_BulkProductImportRunLogStatusCountsProjection.create(
                    status = YawnProjections.groupBy(logs.status),
                    action = YawnProjections.groupBy(logs.rootEntityAction),
                    rowKey = YawnProjections.groupBy(logs.rowKey),
                    count = YawnProjections.countDistinct(logs.rowKey),
                ),
            )
        }.list()
            .associate { logStatusCount ->
                val count = if (logStatusCount.rowKey == null) 1L else logStatusCount.count
                StatusActionRowKeyTriplet(logStatusCount.status, logStatusCount.action, logStatusCount.rowKey) to count
            }
            .toMutableMap()

        var productsUpdatedCount = 0L
        var productsUnchangedCount = 0L
        var productsCreatedCount = 0L
        var productsDraftCreatedCount = 0L
        var productsDeletedCount = 0L
        var productsWithErrors = 0L
        var productsWithWarnings = 0L
        var productsWithQualityIssues = 0L

        for (rowKey in logStatusCounts.keys.map { it.rowKey }.distinct()) {
            val updatedRowCount = logStatusCounts[StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_UPDATED, rowKey)] ?: 0L
            // If a Product has an updated row, the product is updated and not unchanged
            if (updatedRowCount > 0) {
                logStatusCounts.remove(StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_UNCHANGED, rowKey))
            }
            val unchangedRowCount =
                logStatusCounts[StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_UNCHANGED, rowKey)] ?: 0L
            val createdRowCount = logStatusCounts[StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_CREATED, rowKey)] ?: 0L
            val draftCreatedRowCount =
                logStatusCounts[StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_CREATED_DRAFT, rowKey)] ?: 0L
            val deletedRowCount = logStatusCounts[StatusActionRowKeyTriplet(ROW_SUCCESS, ENTITY_DELETED, rowKey)] ?: 0L
            val errorRowCount = logStatusCounts[StatusActionRowKeyTriplet(ERROR_INVALID_ROW, rowKey = rowKey)] ?: 0L
            val warningRowCount = logStatusCounts[StatusActionRowKeyTriplet(ROW_WARNING, rowKey = rowKey)] ?: 0L
            val qualityIssueRowCount =
                logStatusCounts[StatusActionRowKeyTriplet(ROW_LISTING_QUALITY_WARNING, rowKey = rowKey)] ?: 0L

            productsUpdatedCount += updatedRowCount
            productsUnchangedCount += unchangedRowCount
            productsCreatedCount += createdRowCount
            productsDraftCreatedCount += draftCreatedRowCount
            productsDeletedCount += deletedRowCount
            productsWithErrors += errorRowCount
            productsWithWarnings += warningRowCount
            productsWithQualityIssues += qualityIssueRowCount
        }

        return BulkProductImportRunOverview(
            productsCreatedCount = productsCreatedCount,
            productsDraftCreatedCount = productsDraftCreatedCount,
            productsUpdatedCount = productsUpdatedCount,
            productsUnchangedCount = productsUnchangedCount,
            productsWithErrorsCount = productsWithErrors,
            productsDeletedCount = productsDeletedCount,
            productsWithWarningsCount = productsWithWarnings,
            fileIsInvalid = (logStatusCounts[StatusActionRowKeyTriplet(ERROR_INVALID_FILE)] ?: 0L) != 0L,
            productsWithQualityIssuesCount = productsWithQualityIssues,
        )
    }

    fun getBatchOperationTokenWithImportRun(
        session: ReadSession,
        token: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): Token<BATCH_OPERATION>? {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunTable) { importRuns ->
            addEq(importRuns.token, token)
            project(importRuns.batchOperationToken)
        }.distinct().uniqueResult()
    }

    data class StatusActionRowKeyTriplet(
        val status: BulkProductImportRunLog.ImportStatus,
        val action: BulkProductImportRunLog.EntityAction? = null,
        val rowKey: String? = null,
    )

    @YawnProjection
    data class BulkProductImportRunLogStatusCounts(
        val status: BulkProductImportRunLog.ImportStatus,
        val action: BulkProductImportRunLog.EntityAction?,
        val rowKey: String?,
        val count: Long,
    )
}
