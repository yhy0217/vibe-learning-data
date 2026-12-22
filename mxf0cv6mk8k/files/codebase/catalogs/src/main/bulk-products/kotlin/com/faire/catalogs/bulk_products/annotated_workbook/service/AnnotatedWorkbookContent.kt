package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.proto.data.BulkProductImportIssue

internal data class AnnotatedWorkbookContent(
    val productSheetName: String,
    val rows: Map<Int, AnnotatedRow>,
    val fileIssues: List<BulkProductImportIssue>,
    val resultForRowsWithoutOutcome: ImportRowResult?,
    val rowSelection: AnnotatedRowSelection? = null,
)

internal data class AnnotatedRowSelection(
    val rowNumbers: Set<Int>,
    val productNameColumnIdentifiers: Set<String>,
)

internal data class AnnotatedRow(
    val result: ImportRowResult?,
    val issues: List<BulkProductImportIssue>,
    val createdProductToken: String?,
)

internal enum class ImportRowResult {
    NOT_IMPORTED,
    CREATED,
    SAVED_AS_DRAFT,
    UPDATED,
    UNCHANGED,
    DELETED,
    NOT_PROCESSED,
}
