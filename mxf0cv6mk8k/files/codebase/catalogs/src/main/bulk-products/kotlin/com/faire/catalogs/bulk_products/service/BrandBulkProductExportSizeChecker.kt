@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.brand.InternalBrandProductCountsClient
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandBulkProductExportSizeChecker @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val internalBrandProductCountsClient: InternalBrandProductCountsClient,
    private val bulkProductInventoryCountSourceResolver: BulkProductInventoryCountSourceResolver,
) {
    /**
     * Decides whether an export should be routed to the async path instead of served synchronously.
     * Uses conservative overcounting (ignores per-product option caps). The bounded probe never scans
     * past the configured export limit + 1 rows, except when the export carries an INVENTORY_COUNT
     * product filter: [BrandCatalogExportQueries] materializes all matching product tokens before this
     * offset applies. Bounding that branch is tracked separately.
     */
    fun isExportTooLarge(exportFilters: ExportProductFilters): Boolean {
        val exportLimit = settings.get(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS)

        // Fast path: check if activeProductsCount is within 80% of threshold
        // This avoids more expensive counting when we can quickly determine the result
        val fastPathResult = isTooLargeByActiveProductCount(exportFilters, exportLimit)

        if (fastPathResult != null) {
            return fastPathResult
        }

        // Fallback to a bounded existence probe
        return transactor.callReplicaReadOnly { session ->
            hasMoreActiveProductOptionsThanLimit(session, exportFilters, exportLimit)
        }
    }

    /**
     * Returns whether more than [exportLimit] active product options match the export filters,
     * without ever counting past [exportLimit] + 1 rows, subject to the INVENTORY_COUNT caveat
     * documented on [isExportTooLarge].
     * Uses conservative overcounting (ignores per-product option caps) for performance.
     */
    private fun hasMoreActiveProductOptionsThanLimit(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        exportLimit: Long,
    ): Boolean {
        require(exportLimit <= Int.MAX_VALUE) {
            "exportLimit ($exportLimit) exceeds Int.MAX_VALUE and cannot be used as a bounded query offset"
        }

        val includeUnpublished = exportFilters.includeUnpublished ?: false
        val optionStates = if (includeUnpublished) {
            listOf(PUBLISHED, UNPUBLISHED, DRAFT)
        } else {
            listOf(PUBLISHED, DRAFT)
        }

        return BrandCatalogExportQueries.hasMoreOptionsThan(
            session = session,
            exportFilters = exportFilters,
            inventoryCountSource = bulkProductInventoryCountSourceResolver.resolveInSession(
                session = session,
                brandToken = exportFilters.brandToken,
            ),
            optionStates = optionStates,
            limit = exportLimit.toInt(),
        )
    }

    /**
     * Fast path check: if activeProductsCount is within 80% of the export limit and no specific filters
     * are applied, we can quickly determine if the export would be too large.
     * Returns the result if we can determine it from activeProductsCount, null if we need the bounded probe.
     */
    private fun isTooLargeByActiveProductCount(
        exportFilters: ExportProductFilters,
        exportLimit: Long,
    ): Boolean? {
        // Only use fast path when no specific product filters are applied
        // This ensures we're checking the full catalog size
        if (exportFilters.productTokens != null || exportFilters.productFilters != null) {
            return null
        }

        val activeProductsCount = internalBrandProductCountsClient.getActiveProductsCount(exportFilters.brandToken)
            ?: return null

        // Use 80% threshold for fast path detection
        val fastPathThreshold = (0.8 * exportLimit).toLong()

        return if (activeProductsCount > fastPathThreshold) true else null
    }
}
