package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.images.ImageData

sealed interface ImageDownloadResult {
    class Success(val image: ImageData) : ImageDownloadResult
    data object SuccessWithoutPersist : ImageDownloadResult
    class Error(
        val error: BulkImportError,
        val reason: BulkImageFailureReason,
        val httpStatus: Int? = null,
    ) : ImageDownloadResult
}
