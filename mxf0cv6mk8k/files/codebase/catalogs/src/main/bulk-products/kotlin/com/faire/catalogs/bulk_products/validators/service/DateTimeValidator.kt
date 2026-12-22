package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrderabilityValidDateTime
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import jakarta.inject.Inject
import org.joda.time.DateTime

internal class DateTimeValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
) : ProductOrOptionDataValidator {
    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData

        val invalidColumnNames = listOfNotNull(
            validateDateTime(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.ship_by_header"),
                ProductOrOptionData::shipByStartDate,
            ),
            validateDateTime(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.ship_by_end_header"),
                ProductOrOptionData::shipByEndDate,
            ),
            validateDateTime(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.order_by_header"),
                ProductOrOptionData::orderByDate,
            ),
            validateDateTime(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.restock_date_header"),
                ProductOrOptionData::restockDate,
            ),
        )

        if (invalidColumnNames.isNotEmpty()) {
            logger.logRowError(
                productOrOptionDataRow,
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.incorrect_product_date_fields",
                    stringTranslator.concatenateListWithAnd(invalidColumnNames),
                ),
            )
            return false
        }

        return true
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean = true

    override val applicableImportTypes: Set<ImportType> = setOf(
        VALIDATION_ONLY,
        BULK_UPLOADER,
    )

    private fun validateDateTime(
        productOrOptionData: ProductOrOptionData,
        columnName: String,
        fieldExtractor: (ProductOrOptionData) -> DateTime?,
    ): String? {
        return if (!ProductOrderabilityValidDateTime.isValidTimestamp(fieldExtractor(productOrOptionData))) {
            columnName
        } else {
            null
        }
    }
}
