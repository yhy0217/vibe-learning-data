package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.BulkProductImportRun

internal interface ProductOrOptionDataValidator {
    // Return if the validation passed
    fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean

    fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean

    val applicableImportTypes: Set<BulkProductImportRun.ImportType>
}
