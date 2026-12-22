package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.FaireMoney
import com.faire.settings.Settings
import com.faire.xlsx.columns.EditablePriceColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MISSING_REQUIRED_FIELD_KEY = "xlsx_bulk_uploader.error.missing_required_field"

@Singleton
internal class MandatoryColumnsValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData

        val missingFields = listOfNotNull(
            validateFieldProvided(
                PRODUCT_NAME,
                stringTranslator.get("xlsx_bulk_uploader.product_name_header"),
                productOrOptionData.name,
            ),
        ).toMutableList()

        if (!productOrOptionData.noSellingMethod()) {
            missingFields.addAll(
                listOfNotNull(
                    validateFieldProvided(
                        SELLING_METHOD,
                        stringTranslator.get("xlsx_bulk_uploader.selling_method_header"),
                        productOrOptionData.getSellingMethod(),
                    ),
                    validateFieldProvided(
                        MINIMUM_ORDER_QUANTITY,
                        stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
                        productOrOptionData.minOrderQuantity,
                    ),
                ),
            )
        }

        if (missingFields.isEmpty()) {
            return true
        }

        val logsOneErrorPerField = productOrOptionData.brandToken
            ?.let { settings.get(it, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } == true
        if (logsOneErrorPerField) {
            for (missingField in missingFields) {
                logger.logRowError(
                    productOrOptionDataRow,
                    stringTranslator.getError(MISSING_REQUIRED_FIELD_KEY, missingField.header)
                        .copy(columnIdentifier = missingField.columnIdentifier.name),
                )
            }
        } else {
            logger.logRowError(
                productOrOptionDataRow,
                stringTranslator.getError(
                    MISSING_REQUIRED_FIELD_KEY,
                    missingFields.joinToString(", ") { it.header },
                ),
            )
        }

        return false
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean = true

    private fun validateFieldProvided(
        columnIdentifier: ProductColumnIdentifier,
        header: String,
        fieldValue: Any?,
    ): MissingField? {
        return if (fieldValue == null ||
            (fieldValue is String && fieldValue.isBlank()) ||
            (fieldValue is FaireMoney && fieldValue == EditablePriceColumn.BLANK)
        ) {
            MissingField(columnIdentifier, header)
        } else {
            null
        }
    }

    private data class MissingField(
        val columnIdentifier: ProductColumnIdentifier,
        val header: String,
    )
}
