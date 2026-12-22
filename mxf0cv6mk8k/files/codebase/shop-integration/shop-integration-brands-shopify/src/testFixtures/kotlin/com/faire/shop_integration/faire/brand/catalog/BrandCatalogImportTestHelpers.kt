package com.faire.shop_integration.faire.brand.catalog

import org.assertj.core.api.ObjectAssert

internal fun ObjectAssert<DbBrandCatalogImport>.hasProductCounts(
    total: Long,
    validated: Int,
    deduplicated: Int,
    duplicated: Int,
    duplicatedVariants: Int,
    imported: Long,
    importedVariants: Int,
    failed: Int,
    failedVariants: Int,
) {
    extracting { it.total_products_count }.isEqualTo(total)
    extracting { it.validatedProductsCount }.isEqualTo(validated)
    extracting { it.deduplicatedProductsCount }.isEqualTo(deduplicated)
    extracting { it.duplicatedProductsCount }.isEqualTo(duplicated)
    extracting { it.duplicatedProductVariantsCount }.isEqualTo(duplicatedVariants)
    extracting { it.imported_products_count }.isEqualTo(imported)
    extracting { it.imported_product_variants_count }.isEqualTo(importedVariants)
    extracting { it.failedProductsCount }.isEqualTo(failed)
    extracting { it.failedProductVariantsCount }.isEqualTo(failedVariants)
}

internal fun ObjectAssert<DbBrandCatalogImport>.hasZeroProductCounts() {
    return this.hasProductCounts(
        total = 0,
        validated = 0,
        deduplicated = 0,
        duplicated = 0,
        duplicatedVariants = 0,
        imported = 0,
        importedVariants = 0,
        failed = 0,
        failedVariants = 0,
    )
}
