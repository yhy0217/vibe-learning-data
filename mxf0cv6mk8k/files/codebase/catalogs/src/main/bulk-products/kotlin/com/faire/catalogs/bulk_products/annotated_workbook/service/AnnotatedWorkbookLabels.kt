package com.faire.catalogs.bulk_products.annotated_workbook.service

import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class AnnotatedWorkbookLabels(
    val resultHeader: String,
    val issuesHeader: String,
    val issueCodesHeader: String,
    val importIssuesSheetName: String,
    val rowResults: Map<ImportRowResult, String>,
)

@Singleton
internal class AnnotatedWorkbookLabelsProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val sheetNames: BulkUploaderSheetNames,
) {
    fun get(localeKey: LocaleKey): AnnotatedWorkbookLabels {
        return AnnotatedWorkbookLabels(
            resultHeader = stringTranslator.get(localeKey, "xlsx_bulk_uploader.import_result.result_header"),
            issuesHeader = stringTranslator.get(localeKey, "xlsx_bulk_uploader.import_result.issues_header"),
            issueCodesHeader = stringTranslator.get(localeKey, "xlsx_bulk_uploader.import_result.issue_codes_header"),
            importIssuesSheetName = sheetNames.importIssues(localeKey),
            rowResults = ImportRowResult.entries.associateWith { stringTranslator.get(localeKey, it.labelKey()) },
        )
    }

    private fun ImportRowResult.labelKey(): String {
        return when (this) {
            ImportRowResult.NOT_IMPORTED -> "xlsx_bulk_uploader.import_result.not_imported"
            ImportRowResult.CREATED -> "xlsx_bulk_uploader.import_result.created"
            ImportRowResult.SAVED_AS_DRAFT -> "xlsx_bulk_uploader.import_result.saved_as_draft"
            ImportRowResult.UPDATED -> "xlsx_bulk_uploader.import_result.updated"
            ImportRowResult.UNCHANGED -> "xlsx_bulk_uploader.import_result.unchanged"
            ImportRowResult.DELETED -> "xlsx_bulk_uploader.import_result.deleted"
            ImportRowResult.NOT_PROCESSED -> "xlsx_bulk_uploader.import_result.not_processed"
        }
    }
}
