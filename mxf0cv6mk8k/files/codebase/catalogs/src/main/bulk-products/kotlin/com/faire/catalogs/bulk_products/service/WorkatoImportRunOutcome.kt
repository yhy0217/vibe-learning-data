package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkProductImportRun

data class WorkatoImportRunOutcome(
    val resolvedMode: BulkProductImportRun.Mode,
    val importStatus: BulkProductImportRun.ImportStatus,
    val hasPersistedOverview: Boolean,
    val fileIsInvalid: Boolean?,
    val productsWithErrorsCount: Long?,
    val productsCreatedCount: Long?,
    val productsUpdatedCount: Long?,
)
