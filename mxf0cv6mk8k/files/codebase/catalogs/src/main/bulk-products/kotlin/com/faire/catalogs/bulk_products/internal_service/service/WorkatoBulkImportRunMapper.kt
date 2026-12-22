package com.faire.catalogs.bulk_products.internal_service.service

import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.FILE_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse.BulkImportRunError.Severity.ROW_ERROR
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.COMPLETE
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.IN_PROGRESS
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Status.STATUS_UNKNOWN
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse.Summary
import com.faire.common.nullIfBlank
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_FILE
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_LISTING_QUALITY_WARNING
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.RunLevelBulkProductImportRunLog
import com.faire.proto.languages.Language

internal object WorkatoBulkImportRunMapper {
    fun toStatusResponse(
        details: BulkProductImportRunDetails,
        hasPersistedOverview: Boolean,
        importLanguage: Language,
    ): GetBulkImportRunResponse = GetBulkImportRunResponse(
        runToken = details.run?.token,
        status = toWorkatoStatus(details.run?.status, hasPersistedOverview),
        summary = if (hasPersistedOverview) {
            details.runOverview?.let { toWorkatoSummary(it) }
        } else {
            null
        },
        importLanguage = importLanguage,
    )

    fun toErrorsResponse(
        runLevelLogs: List<RunLevelBulkProductImportRunLog>,
        groupedLogs: List<GroupedBulkProductImportRunLog>,
    ): GetBulkImportRunErrorsResponse = GetBulkImportRunErrorsResponse(
        errors = runLevelLogs.mapNotNull { toWorkatoError(it) } + groupedLogs.mapNotNull { toWorkatoError(it) },
    )

    fun isPassComplete(importStatus: ImportStatus?, hasPersistedOverview: Boolean): Boolean =
        importStatus in setOf(ImportStatus.COMPLETE, PENDING) && hasPersistedOverview

    private fun toWorkatoStatus(
        importStatus: ImportStatus?,
        hasPersistedOverview: Boolean,
    ): Status = when (importStatus) {
        ImportStatus.IN_PROGRESS, SUBMITTED, MAPPING -> IN_PROGRESS
        ImportStatus.COMPLETE, PENDING -> if (hasPersistedOverview) COMPLETE else IN_PROGRESS
        else -> STATUS_UNKNOWN
    }

    private fun toWorkatoSummary(overview: BulkProductImportRunOverview): Summary = Summary(
        fileIsInvalid = overview.fileIsInvalid,
        rowsWithErrorsCount = overview.productsWithErrorsCount,
        rowsWithWarningsCount = (overview.productsWithWarningsCount ?: 0L) +
            (overview.productsWithQualityIssuesCount ?: 0L),
        productsCreatedCount = (overview.productsCreatedCount ?: 0L) + (overview.productsDraftCreatedCount ?: 0L),
        productsUpdatedCount = overview.productsUpdatedCount,
        productsUnchangedCount = overview.productsUnchangedCount,
        productsDeletedCount = overview.productsDeletedCount,
    )

    private fun toWorkatoError(log: RunLevelBulkProductImportRunLog): BulkImportRunError? {
        val severity = severityOf(log.status) ?: return null
        return BulkImportRunError(
            severity = severity,
            message = log.englishStatusMessage ?: log.statusMessage,
        )
    }

    private fun toWorkatoError(log: GroupedBulkProductImportRunLog): BulkImportRunError? {
        val severity = severityOf(log.status) ?: return null
        return BulkImportRunError(
            rowNumberStart = log.rowNumberStart,
            rowNumberEnd = log.rowNumberEnd,
            productName = log.productName?.nullIfBlank(),
            severity = severity,
            message = log.englishStatusMessage ?: log.statusMessage,
        )
    }

    private fun severityOf(status: BulkProductImportRunLog.ImportStatus?): Severity? = when (status) {
        ERROR_INVALID_FILE -> FILE_ERROR
        ERROR_INVALID_ROW -> ROW_ERROR
        ROW_WARNING, ROW_LISTING_QUALITY_WARNING -> Severity.ROW_WARNING
        else -> null
    }
}
