package com.faire.catalogs.bulk_products.persistence.queries

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLogTable
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions

internal object CreatedProductOutcomeLogQueries {
    fun findCreatedProductOutcomeLogs(
        session: ReadSession,
        importRunId: Id<DbCatalogsBulkProductImportRun>,
        afterLogId: Id<DbCatalogsBulkProductImportRunLog>?,
        limit: Int,
    ): List<CreatedProductOutcomeLog> {
        return session.createYawnProjectedCriteria(DbCatalogsBulkProductImportRunLogTable) { logs ->
            addEq(logs.deleted, false)
            val importRuns = join(logs.bulkProductImportRun)
            addEq(importRuns.id, importRunId)
            if (afterLogId != null) {
                addGt(logs.id, afterLogId)
            }
            addOr(
                YawnRestrictions.and(
                    YawnRestrictions.eq(logs.status, BulkProductImportRunLog.ImportStatus.ROW_SUCCESS),
                    YawnRestrictions.`in`(logs.rootEntityAction, listOf(ENTITY_CREATED, ENTITY_CREATED_DRAFT)),
                ),
                YawnRestrictions.and(
                    YawnRestrictions.eq(logs.status, BulkProductImportRunLog.ImportStatus.ROW_WARNING),
                    YawnRestrictions.isNotNull(logs.rowKey),
                    YawnRestrictions.isNotNull(logs.statusMessage),
                ),
            )
            orderAsc(logs.id)
            project(
                CreatedProductOutcomeLogQueries_CreatedProductOutcomeLogProjection.create(
                    id = logs.id,
                    status = logs.status,
                    rowNumber = logs.rowNumber,
                    rootEntityToken = logs.rootEntityToken,
                    rootEntityAction = logs.rootEntityAction,
                    rowKey = logs.rowKey,
                    draftOrigin = logs.draftOrigin,
                    errorCode = logs.errorCode,
                ),
            )
        }.maxResults(limit).list()
    }

    @YawnProjection
    data class CreatedProductOutcomeLog(
        val id: Id<DbCatalogsBulkProductImportRunLog>,
        val status: BulkProductImportRunLog.ImportStatus,
        val rowNumber: Int?,
        val rootEntityToken: String?,
        val rootEntityAction: BulkProductImportRunLog.EntityAction?,
        val rowKey: String?,
        val draftOrigin: BulkProductImportRunLog.DraftOrigin?,
        val errorCode: BulkProductImportIssue.Code?,
    )
}
