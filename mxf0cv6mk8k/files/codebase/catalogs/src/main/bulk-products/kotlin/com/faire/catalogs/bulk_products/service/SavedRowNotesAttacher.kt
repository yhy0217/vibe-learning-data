package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.EntityLevelBulkProductImportRunLog

internal object SavedRowNotesAttacher {
    fun attachNotesToSavedRows(
        logs: List<EntityLevelBulkProductImportRunLog>,
    ): List<EntityLevelBulkProductImportRunLog> {
        val noteIssuesByRowNumber = logs
            .filter { it.status == ROW_WARNING && it.rowNumber != null }
            .groupBy(keySelector = { it.rowNumber }, valueTransform = { it.issues })
            .mapValues { (_, issues) -> issues.flatten() }
        if (noteIssuesByRowNumber.isEmpty()) {
            return logs
        }
        return logs.map { log ->
            val noteIssues = noteIssuesByRowNumber[log.rowNumber]
            if (log.status == ROW_SUCCESS && noteIssues != null) {
                log.copy(issues = log.issues + noteIssues)
            } else {
                log
            }
        }
    }
}
