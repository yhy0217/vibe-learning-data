package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET

internal data class ProductOrOptionDataRow(
    val rowNumber: Int,
    val productOrOptionData: ProductOrOptionData,
    val rowGroupHasErrors: Boolean, // TODO(james.oliver): move to ProductOrOptionDataRowChunk
    val linesheetType: LinesheetConfigType = FAIRE_LINESHEET,
)

internal fun ProductOrOptionDataRow.getRowKey(): String {
    // rowKey will be token for existing products and name for new products
    return if (productOrOptionData.token.isNullOrBlank()) {
        productOrOptionData.name
    } else {
        productOrOptionData.token
    }.orEmpty()
}
