package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.validators.service.ProductOrOptionDataValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.BulkProductImportRun
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BulkProductImportValidationApplier @Inject constructor(
    private val allValidators: List<ProductOrOptionDataValidator>,
) {
    fun validate(
        brandToken: Token<BRAND>,
        productOrOptionDataList: List<ProductOrOptionData>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importLogger: ImportLogger,
        importRunType: BulkProductImportRun.ImportType,
    ): Boolean {
        val validators = allValidators.filter { it.applicableImportTypes.contains(importRunType) }
        var rowGroupHasErrors = false

        for (validator in validators) {
            rowGroupHasErrors = rowGroupHasErrors || !validator.validateChunk(
                brandToken = brandToken,
                importType = importRunType,
                productOrOptionDataRows = productOrOptionDataRows,
                logger = importLogger,
            )

            for (index in productOrOptionDataList.indices) {
                rowGroupHasErrors = rowGroupHasErrors ||
                    !validator.validate(
                        productOrOptionDataRows[index],
                        importLogger,
                    )
            }
        }

        return rowGroupHasErrors
    }
}
