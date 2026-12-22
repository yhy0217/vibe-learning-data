package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsValidationOnlyColumnSetGeneratorV2
import com.faire.proto.data.BulkProductImportRun
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ColumnSetGeneratorProvider @Inject constructor(
    private val bulkProductsColumnSetGenerator: BulkProductsColumnSetGenerator,
    private val bulkProductsValidationOnlyColumnSetGenerator: BulkProductsValidationOnlyColumnSetGeneratorV2,
) {
    fun get(importType: BulkProductImportRun.ImportType): BrandBulkProductsColumnSetGenerator {
        return when (importType) {
            BulkProductImportRun.ImportType.BULK_UPLOADER -> bulkProductsColumnSetGenerator
            BulkProductImportRun.ImportType.VALIDATION_ONLY -> bulkProductsValidationOnlyColumnSetGenerator
            BulkProductImportRun.ImportType.ATTRIBUTE_UPLOADER -> error("No ColumnSetGenerator defined for $importType")
        }
    }
}
