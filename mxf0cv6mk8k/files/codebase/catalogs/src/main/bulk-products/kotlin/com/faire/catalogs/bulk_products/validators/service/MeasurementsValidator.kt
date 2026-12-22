package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.MeasurementOptionalCells
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MeasurementsValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ProductOrOptionDataValidator {

    override val applicableImportTypes: Set<BulkProductImportRun.ImportType> = setOf(VALIDATION_ONLY, BULK_UPLOADER)
    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData
        if (productOrOptionData.noSellingMethod()) return true

        if (coreImprovementsEnabled(productOrOptionData)) {
            val droppedCells = MeasurementOptionalCells.dropIncompletePairs(productOrOptionData, stringTranslator)
            if (droppedCells.isNotEmpty()) {
                productOrOptionData.invalidOptionalCells = productOrOptionData.invalidOptionalCells + droppedCells
            }
            return true
        }

        return getMeasurementsImportErrorMessageIfAny(productOrOptionData)?.let { importError ->
            logger.logRowError(
                productOrOptionDataRow,
                importError,
                productOrOptionData.token?.toToken(),
            )
            false
        } ?: true
    }

    private fun getMeasurementsImportErrorMessageIfAny(productOrOptionData: ProductOrOptionData): BulkImportError? {
        return when {
            (productOrOptionData.hasItemWeightValue() && productOrOptionData.itemWeightUnit == null) ||
                (productOrOptionData.hasCaseWeightValue() && productOrOptionData.caseWeightUnit == null) ->
                stringTranslator.getError("xlsx_bulk_uploader.error.weight_value_with_no_units")
            (productOrOptionData.hasItemDimensionsValue() && productOrOptionData.itemDistanceUnit == null) ||
                (productOrOptionData.hasCaseDimensionsValue() && productOrOptionData.caseDistanceUnit == null) ->
                stringTranslator.getError("xlsx_bulk_uploader.error.dimension_value_with_no_units")

            else -> null
        }
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean = true

    private fun coreImprovementsEnabled(productOrOptionData: ProductOrOptionData): Boolean {
        return productOrOptionData.brandToken
            ?.let { settings.get(it, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } == true
    }
}
