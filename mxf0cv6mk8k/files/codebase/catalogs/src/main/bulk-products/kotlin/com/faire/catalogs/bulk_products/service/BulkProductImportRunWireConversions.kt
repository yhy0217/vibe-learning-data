package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunOverview
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunOverview

internal fun DbCatalogsBulkProductImportRun.toWire(): BulkProductImportRun {
    return BulkProductImportRun(
        token = token.id,
        documentId = documentId,
        status = status,
        type = type,
        linesheetType = linesheetType,
        createdAt = createdAt.millis,
        updatedAt = updatedAt.millis,
        documentToken = documentToken?.id,
        mode = resolvedMode,
    )
}

internal fun DbCatalogsBulkProductImportRunOverview.toWire(): BulkProductImportRunOverview {
    return BulkProductImportRunOverview(
        productsCreatedCount = productsCreatedCount,
        productsDraftCreatedCount = productsDraftCreatedCount,
        productsUpdatedCount = productsUpdatedCount,
        productsUnchangedCount = productsUnchangedCount,
        productsWithErrorsCount = productsWithErrorsCount,
        productsWithWarningsCount = productsWithWarningsCount,
        productsDeletedCount = productsDeletedCount,
        fileIsInvalid = fileIsInvalid,
        productsWithQualityIssuesCount = productsWithQualityIssuesCount,
    )
}

internal fun DbCatalogsBulkProductImportRunLog.toIssues(): List<BulkProductImportIssue> {
    val message = statusMessage
    if (status == ROW_SUCCESS || message == null) {
        return listOf()
    }
    return listOf(
        BulkProductImportIssue(
            code = errorCode,
            message = message,
            englishMessage = englishStatusMessage,
            columnIdentifier = errorColumnIdentifier,
        ),
    )
}
