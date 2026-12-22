package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KMutableProperty1

@Singleton
internal class OptionNameAndValueValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData
        val errors = mutableListOf<BulkImportError>()

        if (optionName(productOrOptionData).length > NAME_MAX_LENGTH) {
            errors.add(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.option_values_too_long",
                    NAME_MAX_LENGTH - (VARIATION_SEPARATOR.length * 2),
                ),
            )
        }

        // DRAFT products are subject to the option value length check because it prevents a sql exception
        if (productOrOptionData.status == ProductOrOptionStatus.DRAFT && errors.isEmpty()) {
            return true
        }

        for (pair in OPTION_PAIRS) {
            if (!pair.hasMismatch(productOrOptionData)) continue
            errors.add(
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.both_columns_must_be_same_parity",
                    stringTranslator.get(pair.nameHeaderKey),
                    stringTranslator.get(pair.valueHeaderKey),
                ),
            )
        }

        for (error in errors) {
            logger.logRowError(productOrOptionDataRow, error)
        }

        return errors.isEmpty()
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        if (!settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)) {
            return true
        }

        keepExistingOptionsOnEdits(productOrOptionDataRows, logger)

        if (hasDuplicateNormalizedOptionKeys(productOrOptionDataRows)) {
            return true
        }

        val rowsNeedingFallback = productOrOptionDataRows.filter { row ->
            val data = row.productOrOptionData
            data.existingProduct == null &&
                data.status != ProductOrOptionStatus.DELETED &&
                optionName(data).length <= NAME_MAX_LENGTH &&
                OPTION_PAIRS.any { it.hasMismatch(data) }
        }
        if (
            rowsNeedingFallback.isEmpty() ||
            productOrOptionDataRows.any { hasIncompleteMultipleOption(it.productOrOptionData) }
        ) {
            return true
        }

        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }
        val shouldConvertPublished = rowsNeedingFallback.any { row ->
            row.productOrOptionData.status != ProductOrOptionStatus.DRAFT
        }
        if (shouldConvertPublished) {
            for (data in productOrOptionDataList) {
                if (data.status != ProductOrOptionStatus.DELETED) {
                    data.status = ProductOrOptionStatus.DRAFT
                }
            }
        }
        logger.logRowWarning(
            productOrOptionDataRows.first(),
            BulkImportDraftIssueNotes.optionMismatchWarning(
                stringTranslator,
                rowsNeedingFallback.map { it.productOrOptionData },
            ),
        )
        return true
    }

    private fun keepExistingOptionsOnEdits(productOrOptionDataRows: List<ProductOrOptionDataRow>, logger: ImportLogger) {
        for (row in productOrOptionDataRows) {
            val data = row.productOrOptionData
            val existingProduct = data.existingProduct ?: continue
            if (data.status == ProductOrOptionStatus.DELETED || optionName(data).length > NAME_MAX_LENGTH) continue

            val existingVariations = existingProduct.options.firstOrNull()?.variations.orEmpty()
            for ((index, pair) in OPTION_PAIRS.withIndex()) {
                if (!pair.hasMismatch(data)) continue
                val existingName = existingVariations.getOrNull(index)?.name
                val name = pair.name.get(data)
                if (existingName == null) {
                    logger.logRowWarning(row, ignoreStrayOptionCell(data, pair, name))
                } else if (name.isNullOrBlank()) {
                    pair.name.set(data, existingName)
                    logger.logRowWarning(
                        row,
                        BulkImportDraftIssueNotes.optionNameKeptExistingWarning(
                            stringTranslator = stringTranslator,
                            nameColumn = pair.nameColumn,
                            nameHeaderKey = pair.nameHeaderKey,
                            optionName = existingName,
                        ),
                    )
                }
            }
        }
    }

    private fun ignoreStrayOptionCell(data: ProductOrOptionData, pair: OptionPair, name: String?): BulkImportError {
        val isValueStray = name.isNullOrBlank()
        val ignoredValue = if (isValueStray) checkNotNull(pair.value.get(data)) else name
        pair.name.set(data, null)
        pair.value.set(data, null)
        return BulkImportDraftIssueNotes.optionValueKeptExistingWarning(
            stringTranslator = stringTranslator,
            ignoredColumn = if (isValueStray) pair.valueColumn else pair.nameColumn,
            ignoredHeaderKey = if (isValueStray) pair.valueHeaderKey else pair.nameHeaderKey,
            emptyHeaderKey = if (isValueStray) pair.nameHeaderKey else pair.valueHeaderKey,
            ignoredValue = ignoredValue,
        )
    }

    private fun optionName(data: ProductOrOptionData): String {
        return listOfNotNull(data.option1Value, data.option2Value, data.option3Value)
            .joinToString(separator = VARIATION_SEPARATOR)
    }

    private fun hasIncompleteMultipleOption(data: ProductOrOptionData): Boolean {
        val optionNames = productVariationOptionNamesProvider.get()
        return OPTION_PAIRS.any { pair ->
            val name = pair.name.get(data)
            pair.value.get(data).isNullOrBlank() &&
                name != null &&
                optionNames.removeMultipleOptionNameSuffix(name) != name
        }
    }

    private fun hasDuplicateNormalizedOptionKeys(rows: List<ProductOrOptionDataRow>): Boolean {
        val normalizedKeys = rows.asSequence()
            .map { it.productOrOptionData }
            .filter { it.status != ProductOrOptionStatus.DELETED }
            .map { it.key() }
            .toList()
        return normalizedKeys.size != normalizedKeys.toSet().size
    }
}

private class OptionPair(
    val nameColumn: ProductColumnIdentifier,
    val valueColumn: ProductColumnIdentifier,
    val nameHeaderKey: String,
    val valueHeaderKey: String,
    val name: KMutableProperty1<ProductOrOptionData, String?>,
    val value: KMutableProperty1<ProductOrOptionData, String?>,
) {
    fun hasMismatch(data: ProductOrOptionData): Boolean =
        name.get(data).isNullOrBlank() != value.get(data).isNullOrBlank()
}

private val OPTION_PAIRS = listOf(
    OptionPair(
        nameColumn = OPTION_1_NAME,
        valueColumn = OPTION_1_VALUE,
        nameHeaderKey = "xlsx_bulk_uploader.option_1_name_header",
        valueHeaderKey = "xlsx_bulk_uploader.option_1_value_header",
        name = ProductOrOptionData::option1Name,
        value = ProductOrOptionData::option1Value,
    ),
    OptionPair(
        nameColumn = OPTION_2_NAME,
        valueColumn = OPTION_2_VALUE,
        nameHeaderKey = "xlsx_bulk_uploader.option_2_name_header",
        valueHeaderKey = "xlsx_bulk_uploader.option_2_value_header",
        name = ProductOrOptionData::option2Name,
        value = ProductOrOptionData::option2Value,
    ),
    OptionPair(
        nameColumn = OPTION_3_NAME,
        valueColumn = OPTION_3_VALUE,
        nameHeaderKey = "xlsx_bulk_uploader.option_3_name_header",
        valueHeaderKey = "xlsx_bulk_uploader.option_3_value_header",
        name = ProductOrOptionData::option3Name,
        value = ProductOrOptionData::option3Value,
    ),
)
