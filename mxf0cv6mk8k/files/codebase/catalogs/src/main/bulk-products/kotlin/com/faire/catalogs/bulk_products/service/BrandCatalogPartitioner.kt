package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.service.InventoryCountSource
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCatalogPartitioner @Inject constructor(
    private val transactor: Transactor,
    private val bulkProductInventoryCountSourceResolver: BulkProductInventoryCountSourceResolver,
) {

    fun getPartitions(
        exportFilters: ExportProductFilters,
        maxOptionsPerPartition: Int,
    ): List<Partition> {
        require(maxOptionsPerPartition > 0) { "Must have at least one option per partition" }

        return transactor.callReplicaReadOnly { session ->
            val inventoryCountSource = bulkProductInventoryCountSourceResolver.resolveInSession(
                session = session,
                brandToken = exportFilters.brandToken,
            )
            var partitionStart = getPartitionStart(session, exportFilters, inventoryCountSource)
                ?: return@callReplicaReadOnly listOf()

            var partitionBreak = getNextPartitionBreak(
                session,
                exportFilters,
                inventoryCountSource,
                maxOptionsPerPartition,
            )
            val partitions = mutableListOf(Partition(partitionStart, partitionBreak.partitionEnd))

            while (partitionBreak.nextPartitionStart != null) {
                partitionStart = partitionBreak.nextPartitionStart
                partitionBreak = getNextPartitionBreak(
                    session,
                    exportFilters,
                    inventoryCountSource,
                    maxOptionsPerPartition,
                    partitionBreak.partitionEnd,
                )
                partitions.add(Partition(partitionStart, partitionBreak.partitionEnd))
            }

            partitions
        }
    }

    private fun getNextPartitionBreak(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        maxOptionsPerPartition: Int,
        lastPartitionEnd: PartitionBookmark? = null,
    ): PartitionBreak {
        // Estimate the next partition break by ordering options by product name and id and grabbing the product names and
        // ids corresponding to the Nth and N+1th product option (where N = maxOptionsPerPartition)
        val approximatePartitionBreak = getNextPartitionBreakApproximate(
            session,
            exportFilters,
            inventoryCountSource,
            maxOptionsPerPartition,
            lastPartitionEnd,
        )

        // Partially full last partition, just return the end of the last partition
        if (approximatePartitionBreak.isEmpty()) {
            return PartitionBreak(
                partitionEnd = getPartitionEnd(session, exportFilters, inventoryCountSource)!!,
                nextPartitionStart = null,
            )
        }

        // Full last partition, our estimate was exact.
        if (approximatePartitionBreak.size == 1) {
            return PartitionBreak(
                partitionEnd = approximatePartitionBreak.single(),
                nextPartitionStart = null,
            )
        }

        // Check if our estimate needs to be corrected by removing the last product from the partition
        // If these have different product ids it means the ending product does not carry over to the next partition and
        // our estimate was exact
        val isPartitionExact = approximatePartitionBreak.distinctBy { it.productId }.count() == 2
        if (isPartitionExact) {
            return PartitionBreak(
                partitionEnd = approximatePartitionBreak.first(),
                nextPartitionStart = approximatePartitionBreak.drop(1).first(),
            )
        }

        // Remove the last product from our partition (unless the partition only has one product)
        val oldPartitionEnd = approximatePartitionBreak.first()
        val newPartitionEnd = getPartitionEnd(
            session,
            exportFilters,
            inventoryCountSource,
            oldPartitionEnd,
        )

        // If we successfully removed the last product from this partition, that product becomes the start of the next
        // partition
        if (newPartitionEnd != null && newPartitionEnd != lastPartitionEnd) {
            return PartitionBreak(partitionEnd = newPartitionEnd, nextPartitionStart = oldPartitionEnd)
        }

        // Can't remove the last product from this partition (partition of one product)
        // Keep it and get the start of the next partition
        return PartitionBreak(
            partitionEnd = oldPartitionEnd,
            nextPartitionStart = getPartitionStart(session, exportFilters, inventoryCountSource, oldPartitionEnd),
        )
    }

    private fun getPartitionStart(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        afterBookmark: PartitionBookmark? = null,
    ): PartitionBookmark? {
        return BrandCatalogExportQueries.findBookmarksAfter(
            session = session,
            exportFilters = exportFilters,
            inventoryCountSource = inventoryCountSource,
            after = afterBookmark,
            offset = 0,
            maxResults = 1,
        ).firstOrNull()
    }

    private fun getPartitionEnd(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        beforeBookmark: PartitionBookmark? = null,
    ): PartitionBookmark? {
        return BrandCatalogExportQueries.findLastBookmarkBefore(
            session = session,
            exportFilters = exportFilters,
            inventoryCountSource = inventoryCountSource,
            before = beforeBookmark,
        )
    }

    private fun getNextPartitionBreakApproximate(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        maxOptionsPerPartition: Int,
        lastPartitionEnd: PartitionBookmark?,
    ): List<PartitionBookmark> {
        return BrandCatalogExportQueries.findBookmarksAfter(
            session = session,
            exportFilters = exportFilters,
            inventoryCountSource = inventoryCountSource,
            after = lastPartitionEnd,
            offset = maxOptionsPerPartition - 1,
            maxResults = 2,
        )
    }

    private class PartitionBreak(val partitionEnd: PartitionBookmark, val nextPartitionStart: PartitionBookmark?)

    data class PartitionBookmark(val productName: String, val productId: Id<DbCatalogProduct>)
    data class Partition(val start: PartitionBookmark, val end: PartitionBookmark)
}
