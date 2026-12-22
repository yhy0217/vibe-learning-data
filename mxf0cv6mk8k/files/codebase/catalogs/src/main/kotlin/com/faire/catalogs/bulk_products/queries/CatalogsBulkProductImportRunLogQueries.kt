package com.faire.catalogs.bulk_products.queries

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLogTable
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLogTableDefType
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions

object CatalogsBulkProductImportRunLogQueries {

    fun findLogSummaryRows(
        session: ReadSession,
        runTokens: Collection<Token<BULK_PRODUCT_IMPORT_RUN>>,
    ): List<LogSummaryRow> {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val runs = join(logs.bulkProductImportRun)
            addIn(runs.token, runTokens)

            project(
                CatalogsBulkProductImportRunLogQueries_LogSummaryRowProjection.create(
                    runToken = YawnProjections.groupBy(runs.token),
                    status = YawnProjections.groupBy(logs.status),
                    errorColumnIdentifier = YawnProjections.groupBy(logs.errorColumnIdentifier),
                    englishStatusMessage = YawnProjections.groupBy(logs.englishStatusMessage),
                    distinctRowKeys = YawnProjections.countDistinct(logs.rowKey),
                ),
            )
        }.list()
    }

    @YawnProjection
    data class LogSummaryRow(
        val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        val status: BulkProductImportRunLog.ImportStatus,
        val errorColumnIdentifier: String?,
        val englishStatusMessage: String?,
        val distinctRowKeys: Long,
    )

    fun findEntityLevelLogsByBulkProductImportRun(
        session: ReadSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        limit: Int,
        lastRowNum: Int?,
        lastId: Id<DbCatalogsBulkProductImportRunLog>?,
        fileLevelNotesAtRunLevel: Boolean,
    ): List<DbCatalogsBulkProductImportRunLog> {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.id, importRunId)
            addNotEq(logs.status, ERROR_INVALID_FILE)
            addOr(YawnRestrictions.ne(logs.status, ERROR_INVALID_ROW), YawnRestrictions.isNotNull(logs.rowNumber))
            if (fileLevelNotesAtRunLevel) {
                add(isNotFileLevelNote(logs))
            }
            if (lastRowNum != null) {
                addOr(
                    YawnRestrictions.and(
                        YawnRestrictions.eq(logs.rowNumber, lastRowNum),
                        YawnRestrictions.gt(logs.id, lastId!!),
                    ),
                    YawnRestrictions.gt(logs.rowNumber, lastRowNum),
                )
            }
            orderAsc(logs.rowNumber)
            orderAsc(logs.id)
        }.maxResults(limit).list()
    }

    fun findRunLevelLogsByBulkProductImportRun(
        session: ReadSession,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileLevelNotesAtRunLevel: Boolean,
    ): List<DbCatalogsBulkProductImportRunLog> {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.token, importRunToken)
            val runLevelErrors = YawnRestrictions.or(
                YawnRestrictions.eq(logs.status, ERROR_INVALID_FILE),
                YawnRestrictions.and(
                    YawnRestrictions.eq(logs.status, ERROR_INVALID_ROW),
                    YawnRestrictions.isNull(logs.rowNumber),
                ),
            )
            if (fileLevelNotesAtRunLevel) {
                addOr(
                    runLevelErrors,
                    YawnRestrictions.and(
                        YawnRestrictions.eq(logs.status, BulkProductImportRunLog.ImportStatus.ROW_WARNING),
                        YawnRestrictions.isNull(logs.rowKey),
                    ),
                )
            } else {
                add(runLevelErrors)
            }
        }.list().sortedBy { it.status != ERROR_INVALID_FILE }
    }

    fun isNotFileLevelNote(
        logs: DbCatalogsBulkProductImportRunLogTableDefType,
    ): YawnQueryCriterion<DbCatalogsBulkProductImportRunLog> {
        return YawnRestrictions.or(
            YawnRestrictions.ne(logs.status, BulkProductImportRunLog.ImportStatus.ROW_WARNING),
            YawnRestrictions.isNotNull(logs.rowKey),
        )
    }

    fun getNewProductTokens(
        session: ReadSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.id, importRunId)
            addEq(logs.status, BulkProductImportRunLog.ImportStatus.ROW_SUCCESS)
            addIn(logs.rootEntityAction, listOf(ENTITY_CREATED, ENTITY_CREATED_DRAFT))
            orderAsc(logs.rowNumber)
            orderAsc(logs.createdAt)
            project(logs.rootEntityToken)
        }.list()
            .distinct()
            .mapNotNull { it?.toToken() }
    }

    fun isChunkProcessed(
        session: ReadSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        rowNumbers: List<Int>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.id, importRunId)
            addIn(logs.rowNumber, rowNumbers)
        }.exists()
    }

    fun hasRowErrors(
        session: ReadSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.id, importRunId)
            addEq(logs.status, BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW)
        }.exists()
    }
}
