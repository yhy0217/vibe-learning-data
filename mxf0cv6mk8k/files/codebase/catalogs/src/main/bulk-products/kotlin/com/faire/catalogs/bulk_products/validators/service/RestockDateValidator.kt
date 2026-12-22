package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RestockDateValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData

        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        val isPrePack = productOrOptionData.getPrePackSizeValue(productVariationOptionNames) != null
        if (PrepackRestockDateCheck.isRejected(isPrePack = isPrePack, restockDate = productOrOptionData.restockDate)) {
            logger.logRowError(
                productOrOptionDataRow,
                stringTranslator.getError("xslx_bulk_uploader.error.prepack_restock_date"),
            )
            return false
        }

        if (productOrOptionData.restockDate != null && productOrOptionData.status == ProductOrOptionStatus.UNPUBLISHED) {
            logger.logRowError(
                productOrOptionDataRow,
                stringTranslator.getError("xlsx_bulk_uploader.error.restock_date_needs_published_status"),
            )
            return false
        }

        return true
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean = true
}
