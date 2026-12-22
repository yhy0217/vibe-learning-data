@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore.Companion.CATALOG_EXPIRATION_DAYS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.external.DbBatchOperationItem
import org.joda.time.DateTime

internal enum class BulkProductExportBatchStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    EXPIRED,
}

internal enum class BulkProductExportChunkStatus {
    PENDING,
    SUCCEEDED,
    FAILED,
}

internal data class BulkProductExportItemState(
    val completedAt: DateTime?,
    val errorMessage: String?,
) {
    constructor(dbBatchOperationItem: DbBatchOperationItem) : this(
        completedAt = dbBatchOperationItem.completedAt,
        errorMessage = dbBatchOperationItem.errorMessage,
    )
}

internal object BulkProductExportBatchStatusResolver {
    fun resolveBatchStatus(items: Collection<BulkProductExportItemState>, now: DateTime): BulkProductExportBatchStatus {
        val expiresAt = resolveExpiresAt(items)
        return when {
            items.any { it.errorMessage != null } -> BulkProductExportBatchStatus.FAILED
            items.any { it.completedAt == null } -> BulkProductExportBatchStatus.IN_PROGRESS
            expiresAt != null && !now.isAfter(expiresAt) -> BulkProductExportBatchStatus.COMPLETED
            else -> BulkProductExportBatchStatus.EXPIRED
        }
    }

    fun resolveChunkStatus(item: BulkProductExportItemState?): BulkProductExportChunkStatus {
        return when {
            item?.errorMessage != null -> BulkProductExportChunkStatus.FAILED
            item?.completedAt == null -> BulkProductExportChunkStatus.PENDING
            else -> BulkProductExportChunkStatus.SUCCEEDED
        }
    }

    fun resolveCompletedAt(items: Collection<BulkProductExportItemState>): DateTime? {
        if (items.any { it.completedAt == null }) return null
        return items.mapNotNull { it.completedAt }.maxOrNull()
    }

    fun resolveExpiresAt(items: Collection<BulkProductExportItemState>): DateTime? {
        if (items.any { resolveChunkStatus(it) != BulkProductExportChunkStatus.SUCCEEDED }) return null
        return items.mapNotNull { it.completedAt }.minOrNull()?.plusDays(CATALOG_EXPIRATION_DAYS)
    }
}
