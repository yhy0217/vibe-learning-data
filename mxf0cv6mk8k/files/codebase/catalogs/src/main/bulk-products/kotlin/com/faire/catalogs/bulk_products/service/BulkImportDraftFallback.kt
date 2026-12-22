package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow

internal object BulkImportDraftFallback {
    fun markAsDraft(productOrOptionDataList: List<ProductOrOptionData>) {
        for (productOrOptionData in productOrOptionDataList) {
            if (productOrOptionData.status != ProductOrOptionStatus.DELETED) {
                productOrOptionData.status = ProductOrOptionStatus.DRAFT
            }
        }
    }

    fun logWarning(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        warning: BulkImportError,
    ) {
        importLogger.logRowWarning(
            productOrOptionDataRows.first { it.productOrOptionData.status != ProductOrOptionStatus.DELETED },
            warning,
        )
    }
}
