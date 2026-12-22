package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_DELETED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS

internal data class ImportRowLog(
    val rowNumber: Int,
    val status: ImportStatus,
    val action: EntityAction?,
    val rootEntityToken: String?,
    val issues: List<BulkProductImportIssue>,
)

internal object AnnotatedRowResolver {
    private val CREATED_ACTIONS = setOf(ENTITY_CREATED, ENTITY_CREATED_DRAFT)

    fun combineLogsByRow(rowLogs: List<ImportRowLog>): Map<Int, AnnotatedRow> {
        return rowLogs.groupBy { it.rowNumber }.mapValues { (_, logs) -> resolveRow(logs) }
    }

    fun hasRowSelection(request: BulkProductImportRunAnnotatedFileRequest): Boolean {
        return request.failedRowsOnly == true || request.rowNumbers.isNotEmpty() || request.issueCodes.isNotEmpty()
    }

    fun selectedRowNumbers(request: BulkProductImportRunAnnotatedFileRequest, rows: Map<Int, AnnotatedRow>): Set<Int> {
        if (request.failedRowsOnly == true) {
            return rows.filterValues { it.result == ImportRowResult.NOT_IMPORTED }.keys
        }
        val issueCodes = request.issueCodes.toSet()
        val rowNumbersWithCodes = rows.filterValues { row -> row.issues.any { it.code in issueCodes } }.keys
        return request.rowNumbers.toSet() + rowNumbersWithCodes
    }

    private fun resolveRow(logs: List<ImportRowLog>): AnnotatedRow {
        val errors = logs.filter { it.status == ERROR_INVALID_ROW }
        val successes = logs.filter { it.status == ROW_SUCCESS }
        val issueLogs = errors.ifEmpty { logs }
        return AnnotatedRow(
            result = if (errors.isNotEmpty()) ImportRowResult.NOT_IMPORTED else successes.lastOrNull()?.action?.toResult(),
            issues = issueLogs.flatMap { it.issues }.distinctBy { it.message },
            createdProductToken = successes.lastOrNull { it.action in CREATED_ACTIONS }?.rootEntityToken,
        )
    }

    private fun EntityAction.toResult(): ImportRowResult {
        return when (this) {
            ENTITY_CREATED -> ImportRowResult.CREATED
            ENTITY_CREATED_DRAFT -> ImportRowResult.SAVED_AS_DRAFT
            ENTITY_UPDATED -> ImportRowResult.UPDATED
            ENTITY_UNCHANGED -> ImportRowResult.UNCHANGED
            ENTITY_DELETED -> ImportRowResult.DELETED
        }
    }
}
