package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.REQUESTED
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin.SYSTEM

internal object BulkImportDraftOrigin {
    fun isRequested(productOrOptionDataList: List<ProductOrOptionData>): Boolean {
        val nonDeleted = productOrOptionDataList.filter { it.status != ProductOrOptionStatus.DELETED }
        return nonDeleted.isNotEmpty() && nonDeleted.all { it.sheetStatus == ProductOrOptionStatus.DRAFT }
    }

    fun originForCreateDraft(productOrOptionDataList: List<ProductOrOptionData>): DraftOrigin {
        return if (isRequested(productOrOptionDataList)) REQUESTED else SYSTEM
    }
}
