package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError

sealed interface SaveImageResult {
    class Success(val name: String) : SaveImageResult
    class Error(val error: BulkImportError, val reason: BulkImageFailureReason) : SaveImageResult
}
