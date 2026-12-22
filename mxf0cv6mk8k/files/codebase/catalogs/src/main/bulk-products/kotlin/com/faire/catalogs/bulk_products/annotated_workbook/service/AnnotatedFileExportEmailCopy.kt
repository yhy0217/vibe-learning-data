package com.faire.catalogs.bulk_products.annotated_workbook.service

internal enum class AnnotatedFileExportEmailCopy(val subjectKey: String, val messageKey: String, val ctaKey: String) {
    SUCCESS(
        subjectKey = "xlsx_bulk_uploader.annotated_file_export.email.success.subject",
        messageKey = "xlsx_bulk_uploader.annotated_file_export.email.success.message",
        ctaKey = "xlsx_bulk_uploader.annotated_file_export.email.success.cta",
    ),
    FAILURE(
        subjectKey = "xlsx_bulk_uploader.annotated_file_export.email.fail.subject",
        messageKey = "xlsx_bulk_uploader.annotated_file_export.email.fail.message",
        ctaKey = "xlsx_bulk_uploader.annotated_file_export.email.fail.cta",
    ),
}
