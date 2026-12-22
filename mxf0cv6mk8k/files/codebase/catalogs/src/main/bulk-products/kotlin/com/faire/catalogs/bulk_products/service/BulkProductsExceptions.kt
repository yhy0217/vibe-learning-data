package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError

internal open class ImportException(val error: BulkImportError) : Exception(error.englishMessage)

internal class ProductOrOptionDataPrePackException(error: BulkImportError) : ImportException(error)

internal class DeprecatedColumnException(error: BulkImportError) : ImportException(error)
